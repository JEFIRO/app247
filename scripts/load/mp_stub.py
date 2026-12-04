#!/usr/bin/env python3
"""Stub assíncrono da API Orders Point para carga: uma máquina de estados por pedido.

O desfecho vem do plano (por maquininha), a latência imita a API externa e, depois do
tempo de "cartão na maquininha", o stub muda o estado e envia webhook assinado como o
Mercado Pago. Registra evidência para a verificação: criações remotas por
external_reference, valor cobrado e divergência entre token e dono da maquininha.
"""
import argparse
import asyncio
import collections
import hashlib
import hmac
import json
import os
import random
import time
import uuid

import aiohttp
from aiohttp import web

REMOTE = {
    "CREATED": ("created", "created"),
    "APPROVED": ("processed", "accredited"),
    "REJECTED": ("failed", "rejected"),
    "EXPIRED": ("expired", "expired"),
    "CANCELLED": ("canceled", "canceled"),
}
ACTIONS = {"APPROVED": "order.processed", "REJECTED": "order.failed",
           "EXPIRED": "order.expired", "CANCELLED": "order.canceled"}


class Stub:
    def __init__(self, args):
        plan = json.loads(open(args.plan).read())
        self.tokens = plan["tokens"]
        self.points = plan["points"]
        self.args = args
        self.secret = os.environ["LOAD_MP_WEBHOOK_SECRET"].encode()
        self.orders = {}
        self.idempotency = {}
        self.creates_by_reference = collections.Counter()
        self.counters = collections.Counter()
        self.webhook_slots = asyncio.Semaphore(args.webhook_concurrency)
        self.tasks = set()
        self.session = None

    async def latency(self, low, high):
        await asyncio.sleep(random.uniform(low, high) / 1000)

    def body(self, order, state=None):
        status, detail = REMOTE[state or order["state"]]
        return {
            "id": order["id"], "type": "point", "user_id": order["mpUser"],
            "external_reference": order["reference"], "status": status, "status_detail": detail,
            "version": order["version"],
            "config": {"point": {"terminal_id": order["point"], "print_on_terminal": "no_ticket"}},
            "transactions": {"payments": [{
                "id": "pay-" + order["id"], "amount": order["amount"], "status": status,
                "status_detail": detail,
                "payment_method": {"id": "visa", "type": "credit_card", "installments": 1}}]},
        }

    def authorized_user(self, request):
        token = request.headers.get("Authorization", "").removeprefix("Bearer ")
        return self.tokens.get(token)

    def schedule(self, coroutine):
        task = asyncio.ensure_future(coroutine)
        self.tasks.add(task)
        task.add_done_callback(self.tasks.discard)

    async def create(self, request):
        await self.latency(self.args.create_ms_min, self.args.create_ms_max)
        user = self.authorized_user(request)
        if user is None:
            self.counters["unauthorized"] += 1
            return web.json_response({"error": "unauthorized"}, status=401)
        payload = await request.json()
        key = request.headers.get("X-Idempotency-Key")
        reference = payload.get("external_reference")
        point = payload["config"]["point"]["terminal_id"]
        planned = self.points.get(point)
        if planned is None:
            self.counters["unknown_point"] += 1
            return web.json_response({"error": "terminal_not_found"}, status=404)
        if planned["mpUser"] != user:
            self.counters["tenant_mismatch"] += 1
            return web.json_response({"error": "terminal_of_other_account"}, status=403)
        if key in self.idempotency:
            self.counters["idempotent_replay"] += 1
            return web.json_response(self.body(self.orders[self.idempotency[key]]), status=201)

        self.creates_by_reference[reference] += 1
        order_id = "load-" + uuid.uuid4().hex
        order = {"id": order_id, "reference": reference, "mpUser": user, "point": point,
                 "amount": payload["transactions"]["payments"][0]["amount"], "state": "CREATED",
                 "version": 1, "planned": planned["scenario"], "gets": 0}
        self.orders[order_id] = order
        self.idempotency[key] = order_id
        self.counters["orders_created"] += 1
        if planned["scenario"] != "CANCELLED":
            self.schedule(self.settle(order))
        return web.json_response(self.body(order), status=201)

    async def settle(self, order):
        await asyncio.sleep(random.uniform(self.args.card_seconds_min, self.args.card_seconds_max))
        if order["state"] == "CREATED":
            self.transition(order, order["planned"])

    def transition(self, order, state):
        order["state"] = state
        order["version"] += 1
        order["settledAt"] = time.time()
        self.schedule(self.webhook(order, state))

    async def webhook(self, order, state):
        request_id = str(uuid.uuid4())
        timestamp = str(int(time.time() * 1000))
        manifest = f"id:{order['id'].lower()};request-id:{request_id};ts:{timestamp};"
        signature = hmac.new(self.secret, manifest.encode(), hashlib.sha256).hexdigest()
        headers = {"x-signature": f"ts={timestamp},v1={signature}", "x-request-id": request_id}
        payload = {"action": ACTIONS[state], "type": "order", "user_id": order["mpUser"], "live_mode": False,
                   "data": {"id": order["id"], "version": order["version"],
                            "external_reference": order["reference"]}}
        url = f"{self.args.backend}/webhook/mercadopago"
        async with self.webhook_slots:
            for attempt in range(4):
                try:
                    async with self.session.post(url, params={"data.id": order["id"]}, json=payload,
                                                 headers=headers) as response:
                        await response.read()
                        if response.status == 200:
                            self.counters["webhooks_ok"] += 1
                            return
                        self.counters[f"webhook_http_{response.status}"] += 1
                except (aiohttp.ClientError, asyncio.TimeoutError) as error:
                    self.counters[f"webhook_{type(error).__name__}"] += 1
                await asyncio.sleep(2 ** attempt)
        self.counters["webhooks_lost"] += 1

    async def fetch(self, request):
        await self.latency(self.args.get_ms_min, self.args.get_ms_max)
        order = self.orders.get(request.match_info["id"])
        if order is None:
            return web.json_response({"error": "not_found"}, status=404)
        if order["mpUser"] != self.authorized_user(request):
            self.counters["tenant_mismatch_read"] += 1
            return web.json_response({"error": "forbidden"}, status=403)
        order["gets"] += 1
        self.counters["remote_gets"] += 1
        return web.json_response(self.body(order))

    async def cancel(self, request):
        await self.latency(self.args.create_ms_min, self.args.create_ms_max)
        order = self.orders.get(request.match_info["id"])
        if order is None:
            return web.json_response({"error": "not_found"}, status=404)
        if order["mpUser"] != self.authorized_user(request):
            self.counters["tenant_mismatch_cancel"] += 1
            return web.json_response({"error": "forbidden"}, status=403)
        self.counters["remote_cancels"] += 1
        if order["state"] == "CREATED":
            self.transition(order, "CANCELLED")
        return web.json_response(self.body(order))

    async def health(self, _):
        return web.json_response({"status": "UP"})

    async def report(self, _):
        return web.json_response({
            "counters": self.counters,
            "duplicateRemoteCreates": sum(1 for n in self.creates_by_reference.values() if n > 1),
            "orders": [{key: order.get(key) for key in
                        ("id", "reference", "mpUser", "point", "amount", "state", "planned", "gets")}
                       for order in self.orders.values()],
        })


async def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--plan", required=True)
    parser.add_argument("--port", type=int, default=49091)
    parser.add_argument("--backend", required=True)
    parser.add_argument("--create-ms-min", type=float, default=150)
    parser.add_argument("--create-ms-max", type=float, default=400)
    parser.add_argument("--get-ms-min", type=float, default=60)
    parser.add_argument("--get-ms-max", type=float, default=200)
    parser.add_argument("--card-seconds-min", type=float, default=5)
    parser.add_argument("--card-seconds-max", type=float, default=20)
    parser.add_argument("--webhook-concurrency", type=int, default=50)
    args = parser.parse_args()

    stub = Stub(args)
    timeout = aiohttp.ClientTimeout(total=30)
    stub.session = aiohttp.ClientSession(timeout=timeout, connector=aiohttp.TCPConnector(limit=0))
    app = web.Application()
    app.add_routes([
        web.get("/health", stub.health), web.get("/__report", stub.report),
        web.post("/v1/orders", stub.create), web.get("/v1/orders/{id}", stub.fetch),
        web.post("/v1/orders/{id}/cancel", stub.cancel),
    ])
    runner = web.AppRunner(app, access_log=None)
    await runner.setup()
    await web.TCPSite(runner, "127.0.0.1", args.port, backlog=4096).start()
    print(f"[MP-STUB] pronto na porta {args.port}", flush=True)
    await asyncio.Event().wait()


if __name__ == "__main__":
    asyncio.run(main())

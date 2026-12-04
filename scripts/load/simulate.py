#!/usr/bin/env python3
"""Dispara uma compra por Terminal ao mesmo tempo, seguindo o fluxo real do Terminal Python.

Carrinho -> POST /pagamento/terminal/{cart} (retomada após resposta ambígua) ->
cancelamento quando planejado -> polling de /order/{id}/status a cada 10 s, até o estado
terminal. Timeouts e intervalos são os defaults do Terminal.
"""
import argparse
import asyncio
import collections
import json
import random
import statistics
import time
from pathlib import Path

import aiohttp

TERMINAL_STATES = {"APPROVED", "REJECTED", "CANCELLED", "EXPIRED", "REFUNDED"}
RETRYABLE = {"TIMEOUT", "CONN_ERR", 500, 502, 503, 504}


class Metrics:
    def __init__(self):
        self.latencies = collections.defaultdict(list)
        self.statuses = collections.defaultdict(collections.Counter)
        self.codes = collections.defaultdict(collections.Counter)
        self.in_flight = 0
        self.peak_in_flight = 0
        self.settled = 0
        self.max_loop_lag = 0.0


class Client:
    def __init__(self, session, base, read_timeout, metrics):
        self.session = session
        self.base = base
        self.timeout = aiohttp.ClientTimeout(sock_connect=read_timeout, total=read_timeout)
        self.metrics = metrics

    async def call(self, step, method, path, terminal, **kwargs):
        headers = {"X-Terminal-Token": terminal["credential"], "X-Terminal-Id": terminal["terminalId"]}
        started = time.perf_counter()
        self.metrics.in_flight += 1
        self.metrics.peak_in_flight = max(self.metrics.peak_in_flight, self.metrics.in_flight)
        try:
            async with self.session.request(method, self.base + path, headers=headers,
                                            timeout=self.timeout, **kwargs) as response:
                raw = await response.read()
                status = response.status
        except asyncio.TimeoutError:
            status, raw = "TIMEOUT", b""
        except aiohttp.ClientError:
            status, raw = "CONN_ERR", b""
        finally:
            self.metrics.in_flight -= 1
        self.metrics.latencies[step].append(time.perf_counter() - started)
        self.metrics.statuses[step][status] += 1
        body = None
        if raw:
            try:
                body = json.loads(raw)
            except ValueError:
                body = None
        if status != 200 and isinstance(body, dict):
            self.metrics.codes[step][str(body.get("code") or body.get("error") or "SEM_CODIGO")] += 1
        return status, body


async def with_retry(client, step, method, path, terminal, attempts, backoff, **kwargs):
    for attempt in range(attempts):
        status, body = await client.call(step, method, path, terminal, **kwargs)
        if status not in RETRYABLE:
            return status, body
        await asyncio.sleep(backoff * (attempt + 1))
    return status, body


async def purchase(terminal, client, args, start_at, deadline, results):
    await asyncio.sleep(max(0, start_at + random.uniform(0, args.ramp) - time.time()))
    begun = time.time()
    result = {"terminalId": terminal["terminalId"], "empresaId": terminal["empresaId"],
              "planned": terminal["scenario"], "final": None, "polls": 0}
    results.append(result)

    items = [{"productId": i["productId"], "quantity": i["quantity"], "expectedUnitPrice": i["price"],
              "codigoBarras": i["barcode"]} for i in terminal["items"]]
    payload = {"terminalId": terminal["terminalId"], "items": items}
    status, cart = await with_retry(client, "1.carrinho", "POST", "/carrinho", terminal, 3, 2, json=payload)
    if status != 200 or not cart.get("carrinhoId"):
        result["final"] = f"FALHA_CARRINHO:{status}"
        return
    cart_id = cart["carrinhoId"]
    result["cartId"] = cart_id

    pay_path = f"/pagamento/terminal/{cart_id}"
    if terminal["doubleSubmit"]:
        answers = await asyncio.gather(
            with_retry(client, "2.pagamento", "POST", pay_path, terminal, 5, 5),
            with_retry(client, "2.pagamento", "POST", pay_path, terminal, 5, 5))
        status, payment = next((a for a in answers if a[0] == 200), answers[0])
    else:
        status, payment = await with_retry(client, "2.pagamento", "POST", pay_path, terminal, 5, 5)
    if status != 200 or not isinstance(payment, dict) or not payment.get("orderId"):
        result["final"] = f"FALHA_PAGAMENTO:{status}"
        return
    order_id = payment["orderId"]
    result["orderId"] = order_id
    result["paymentSeconds"] = time.time() - begun

    if terminal["scenario"] == "CANCELLED":
        await asyncio.sleep(random.uniform(2, 6))
        await with_retry(client, "3.cancelamento", "POST",
                         f"/pagamento/terminal/order/{order_id}/cancelamento", terminal, 3, 3,
                         params={"terminalId": terminal["terminalId"]})

    await asyncio.sleep(random.uniform(0, args.poll))
    while time.time() < deadline:
        result["polls"] += 1
        status, answer = await client.call("4.status", "GET", f"/order/{order_id}/status", terminal,
                                           params={"terminalId": terminal["terminalId"]})
        if status == 200 and answer.get("status") in TERMINAL_STATES:
            result["final"] = answer["status"]
            result["attemptStatus"] = answer.get("attemptStatus")
            result["seconds"] = time.time() - begun
            client.metrics.settled += 1
            return
        await asyncio.sleep(args.poll)
    result["final"] = "PRESO_NO_DEADLINE"


def percentile(values, q):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(q * len(ordered)))]


def describe(values):
    if not values:
        return {}
    return {"n": len(values), "media": round(statistics.fmean(values), 3), "p50": round(percentile(values, .5), 3),
            "p95": round(percentile(values, .95), 3), "p99": round(percentile(values, .99), 3),
            "max": round(max(values), 3)}


async def watch(metrics, total, stop):
    expected = asyncio.get_running_loop().time()
    last_report = time.time()
    while not stop.is_set():
        await asyncio.sleep(1)
        now = asyncio.get_running_loop().time()
        metrics.max_loop_lag = max(metrics.max_loop_lag, now - expected - 1)
        expected = now
        if time.time() - last_report >= 10:
            last_report = time.time()
            print(f"[SIM] em voo={metrics.in_flight} finalizadas={metrics.settled}/{total}", flush=True)


async def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", required=True)
    parser.add_argument("--plan", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--limit", type=int)
    parser.add_argument("--ramp", type=float, default=1.0, help="janela em segundos do disparo")
    parser.add_argument("--poll", type=float, default=10.0)
    parser.add_argument("--read-timeout", type=float, required=True)
    parser.add_argument("--deadline", type=float, default=900)
    args = parser.parse_args()

    plan = json.loads(args.plan.read_text())[:args.limit]
    metrics = Metrics()
    results = []
    connector = aiohttp.TCPConnector(limit=0, keepalive_timeout=30)
    async with aiohttp.ClientSession(connector=connector) as session:
        client = Client(session, args.base, args.read_timeout, metrics)
        start_at = time.time() + 2
        deadline = start_at + args.deadline
        stop = asyncio.Event()
        monitor = asyncio.ensure_future(watch(metrics, len(plan), stop))
        print(f"[SIM] {len(plan)} compras em janela de {args.ramp}s", flush=True)
        await asyncio.gather(*(purchase(t, client, args, start_at, deadline, results) for t in plan))
        stop.set()
        await monitor
    wall = time.time() - start_at

    finals = collections.Counter(r["final"] for r in results)
    mismatched = [r for r in results if r["final"] != r["planned"]]
    report = {
        "compras": len(plan), "duracaoSegundos": round(wall, 1), "finais": finals,
        "planejado": collections.Counter(r["planned"] for r in results),
        "divergemDoPlanejado": len(mismatched),
        "exemplosDivergentes": [{k: r.get(k) for k in ("orderId", "planned", "final", "attemptStatus")}
                                for r in mismatched[:10]],
        "picoEmVoo": metrics.peak_in_flight, "maiorAtrasoLoopSegundos": round(metrics.max_loop_lag, 3),
        "pollsPorCompra": describe([r["polls"] for r in results if r["polls"]]),
        "ateCobrancaAceita": describe([r["paymentSeconds"] for r in results if "paymentSeconds" in r]),
        "ateResultadoFinal": describe([r["seconds"] for r in results if "seconds" in r]),
        "porEtapa": {step: {"latencia": describe(values), "status": metrics.statuses[step],
                            "codigos": metrics.codes[step]}
                     for step, values in sorted(metrics.latencies.items())},
    }
    args.out.write_text(json.dumps({"report": report, "results": results}, default=str))
    print(json.dumps(report, ensure_ascii=False, indent=2, default=str), flush=True)


if __name__ == "__main__":
    asyncio.run(main())

#!/usr/bin/env python3
"""Confere invariantes financeiros, de estoque e de tenant cruzando banco, stub e simulador."""
import argparse
import collections
import json
import os
import subprocess
import urllib.request
from decimal import Decimal
from pathlib import Path


def sql(query):
    command = ["docker", "compose", "-f", os.environ["LOAD_COMPOSE_FILE"], "exec", "-T", "mysql-load",
               "mysql", "-N", "-B", "-uroot", f"-p{os.environ['LOAD_DB_ROOT_PASSWORD']}", "app247_load"]
    completed = subprocess.run(command, input=query, text=True, capture_output=True, check=True)
    return [line.split("\t") for line in completed.stdout.splitlines() if line]


def scalar(query):
    return int(sql(query)[0][0])


class Checks:
    def __init__(self):
        self.items = []

    def equal(self, name, found, expected=0):
        self.items.append({"check": name, "ok": found == expected, "encontrado": str(found), "esperado": str(expected)})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--stub", required=True)
    parser.add_argument("--simulation", type=Path, required=True)
    parser.add_argument("--plan", type=Path, required=True)
    parser.add_argument("--initial-stock", type=int, default=1000)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()

    stub = json.loads(urllib.request.urlopen(args.stub + "/__report", timeout=60).read())
    simulation = json.loads(args.simulation.read_text())
    plan = json.loads(args.plan.read_text())
    checks = Checks()

    load_filter = "o.empresa_id IN (SELECT id FROM empresa WHERE email LIKE 'carga%')"
    attempts = sql(
        f"SELECT o.id, o.status, o.total_cobrado, o.empresa_id, p.external_reference, p.provider_order_id, p.status "
        f"FROM orders o LEFT JOIN payment_attempt p ON p.order_id = o.id WHERE {load_filter} "
        f"ORDER BY p.attempt_number;")
    # Retry financeiro após estado terminal é legítimo: a Order fica com a última tentativa.
    orders = {row[0]: row for row in attempts}
    status_count = collections.Counter(row[1] for row in orders.values())
    remote_by_reference = {order["reference"]: order for order in stub["orders"]}
    local_references = {row[4] for row in attempts}
    approvals_per_order = collections.Counter(
        row[0] for row in attempts if remote_by_reference.get(row[4], {}).get("state") == "APPROVED")

    accepted = {r["orderId"] for r in simulation["results"] if r.get("orderId")}
    checks.equal("Compra aceita pelo Terminal sem Order no banco", len(accepted - set(orders)))
    checks.equal("Carrinho com mais de uma Order",
                 scalar(f"SELECT COUNT(*) FROM (SELECT carrinho_id FROM orders o WHERE {load_filter} "
                        f"GROUP BY carrinho_id HAVING COUNT(*) > 1) x;"))
    checks.equal("Order aprovada mais de uma vez no Mercado Pago (cobrança dupla)",
                 sum(1 for count in approvals_per_order.values() if count > 1))
    checks.equal("Cobrança remota duplicada (mesmo external_reference)", stub["duplicateRemoteCreates"])
    checks.equal("Cobrança remota sem Order local",
                 sum(1 for o in stub["orders"] if o["reference"] not in local_references))
    checks.equal("Tentativa sem cobrança remota", sum(1 for row in attempts if row[4] not in remote_by_reference))
    checks.equal("Terminal com mais de uma Order", scalar(
        f"SELECT COUNT(*) FROM (SELECT o.terminal_id FROM orders o WHERE {load_filter} "
        f"GROUP BY o.terminal_id HAVING COUNT(*) > 1) x;"))

    expected_local = {"APPROVED": "PROCESSED", "REJECTED": "FAILED", "EXPIRED": "EXPIRED", "CANCELLED": "CANCELED"}
    wrong_state = wrong_amount = 0
    money_local = collections.Counter()
    money_remote = collections.Counter()
    for row in orders.values():
        remote = remote_by_reference.get(row[4])
        if remote is None:
            continue
        if row[1] != expected_local.get(remote["state"]):
            wrong_state += 1
        if Decimal(row[2]) != Decimal(remote["amount"]):
            wrong_amount += 1
        if row[1] == "PROCESSED":
            money_local[row[3]] += Decimal(row[2])
        if remote["state"] == "APPROVED":
            money_remote[row[3]] += Decimal(remote["amount"])
    checks.equal("Estado local diverge do Mercado Pago", wrong_state)
    checks.equal("Valor local diverge do valor cobrado", wrong_amount)
    checks.equal("Empresas com total aprovado divergente",
                 sum(1 for key in set(money_local) | set(money_remote) if money_local[key] != money_remote[key]))
    checks.equal("Order presa em estado não terminal", sum(status_count[s] for s in
                                                          ("PENDING", "CREATED", "AT_TERMINAL", "ACTION_REQUIRED")))

    for name in ("tenant_mismatch", "tenant_mismatch_read", "tenant_mismatch_cancel", "unknown_point", "unauthorized"):
        checks.equal(f"Stub: {name}", stub["counters"].get(name, 0))
    checks.equal("Order com Terminal de outro tenant", scalar(
        f"SELECT COUNT(*) FROM orders o JOIN terminal t ON t.id=o.terminal_id JOIN condominio c ON c.id=t.condominio_id "
        f"WHERE {load_filter} AND (c.id<>o.condominio_id OR c.empresa_id<>o.empresa_id);"))
    checks.equal("Item com produto de outro tenant", scalar(
        f"SELECT COUNT(*) FROM order_item i JOIN orders o ON o.id=i.order_id JOIN produto p ON p.id=i.produto_id "
        f"WHERE {load_filter} AND (p.empresa_id<>o.empresa_id OR i.empresa_id<>o.empresa_id);"))
    checks.equal("Movimento de estoque de outro condomínio", scalar(
        f"SELECT COUNT(*) FROM movimentacao_estoque m JOIN estoque_condominio e ON e.id=m.estoque_condominio_id "
        f"JOIN orders o ON o.id=m.order_id WHERE {load_filter} "
        f"AND (e.condominio_id<>o.condominio_id OR e.empresa_id<>o.empresa_id);"))

    checks.equal("Saldo diferente de inicial + soma do ledger", scalar(
        f"SELECT COUNT(*) FROM estoque_condominio e LEFT JOIN "
        f"(SELECT estoque_condominio_id id, SUM(quantidade) delta FROM movimentacao_estoque GROUP BY 1) m ON m.id=e.id "
        f"WHERE e.empresa_id IN (SELECT id FROM empresa WHERE email LIKE 'carga%') "
        f"AND e.quantidade <> {args.initial_stock} + COALESCE(m.delta,0);"))
    checks.equal("Saldo diferente de inicial − vendido (somente Orders aprovadas)", scalar(
        f"SELECT COUNT(*) FROM estoque_condominio e LEFT JOIN "
        f"(SELECT o.condominio_id c, i.produto_id p, SUM(i.quantidade) q FROM order_item i JOIN orders o ON o.id=i.order_id "
        f"WHERE {load_filter} AND o.status='PROCESSED' GROUP BY 1,2) s ON s.c=e.condominio_id AND s.p=e.produto_id "
        f"WHERE e.empresa_id IN (SELECT id FROM empresa WHERE email LIKE 'carga%') "
        f"AND e.quantidade <> {args.initial_stock} - COALESCE(s.q,0);"))
    checks.equal("Saldo negativo", scalar(
        "SELECT COUNT(*) FROM estoque_condominio e WHERE e.quantidade < 0;"))

    planned = {t["terminalId"]: t["scenario"] for t in plan}
    checks.equal("Resultado no Terminal diverge do planejado",
                 sum(1 for r in simulation["results"] if r["final"] != planned[r["terminalId"]]))
    checks.equal("Terminal informa aprovado sem Order paga", sum(
        1 for r in simulation["results"] if r["final"] == "APPROVED" and orders[r["orderId"]][1] != "PROCESSED"))

    report = {
        "ordersPorStatus": status_count,
        "ordersSemRespostaAoTerminal": len(set(orders) - accepted),
        "ordersComRetryFinanceiro": sum(1 for n in collections.Counter(row[0] for row in attempts).values() if n > 1),
        "aprovadoTotal": str(sum(money_local.values())),
        "aprovadoPorEmpresaMaiorMenor": [str(max(money_local.values(), default=0)), str(min(money_local.values(), default=0))],
        "stub": stub["counters"],
        "webhookInbox": dict(sql("SELECT processing_status, COUNT(*) FROM webhook_event GROUP BY 1;")),
        "carrinhosPorStatus": dict(sql("SELECT c.status, COUNT(*) FROM carrinho c JOIN empresa e ON e.id=c.empresa_id "
                                       "WHERE e.email LIKE 'carga%' GROUP BY 1;")),
        "checks": checks.items,
        "falhas": [c for c in checks.items if not c["ok"]],
    }
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2, default=str))
    print(json.dumps(report, ensure_ascii=False, indent=2, default=str))


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Gera a massa da simulação: SQL multiempresa e o plano de compra de cada Terminal.

Uma compra por Terminal: o domínio só admite uma cobrança ativa por Terminal, então
compras simultâneas de verdade exigem Terminais distintos.
"""
import argparse
import hashlib
import json
import random
import secrets
import uuid
from pathlib import Path

SCENARIOS = (("APPROVED", 0.85), ("REJECTED", 0.07), ("EXPIRED", 0.03), ("CANCELLED", 0.05))
ITEMS_PER_CART = ((1, 45), (2, 30), (3, 15), (4, 10))
HOT_PRODUCT_SHARE = 0.70
DOUBLE_SUBMIT_SHARE = 0.03
INITIAL_STOCK = 1000
BATCH = 1000


def split_by_weight(total, weights, minimum):
    """Reparte `total` proporcionalmente aos pesos, garantindo o mínimo de cada parte."""
    free = total - minimum * len(weights)
    if free < 0:
        raise SystemExit(f"{total} não comporta {len(weights)} partes com mínimo {minimum}")
    scale = sum(weights)
    shares = [minimum + int(free * w / scale) for w in weights]
    for index in range(total - sum(shares)):
        shares[index % len(shares)] += 1
    return shares


def insert(out, table, columns, rows):
    head = f"INSERT INTO {table} ({','.join(columns)}) VALUES\n"
    for start in range(0, len(rows), BATCH):
        out.write(head + ",\n".join(rows[start:start + BATCH]) + ";\n")


def quoted(value):
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "TRUE" if value else "FALSE"
    if isinstance(value, (int, float)):
        return str(value)
    return "'" + str(value).replace("\\", "\\\\").replace("'", "''") + "'"


def row(*values):
    return "(" + ",".join("@now" if v == "@now" else quoted(v) for v in values) + ")"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--terminals", type=int, default=10000)
    parser.add_argument("--empresas", type=int, default=25)
    parser.add_argument("--condominios", type=int, default=1000)
    parser.add_argument("--products", type=int, default=30)
    parser.add_argument("--seed", type=int, default=247)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()

    rng = random.Random(args.seed)
    new_id = lambda: str(uuid.UUID(int=rng.getrandbits(128), version=4))
    args.out.mkdir(parents=True, exist_ok=True)

    # Empresas de tamanhos desiguais: poucas grandes e várias pequenas.
    weights = [1 / (index + 1) ** 0.8 for index in range(args.empresas)]
    condos_per_empresa = split_by_weight(args.condominios, weights, 3)
    terminal_weights = [rng.uniform(0.3, 1.7) for _ in range(args.condominios)]
    terminals_per_condo = split_by_weight(args.terminals, terminal_weights, 2)

    empresas, enderecos, condominios, terminais, produtos, barcodes = [], [], [], [], [], []
    estoques, contas, ativas, bindings = [], [], [], []
    plan, points = [], {}
    tokens = {}
    outcomes, shares = zip(*SCENARIOS)
    sizes, size_weights = zip(*ITEMS_PER_CART)
    condo_cursor = terminal_cursor = barcode_cursor = 0

    for e in range(args.empresas):
        empresa_id = new_id()
        mp_conta_id = new_id()
        mp_user = f"load-mp-user-{e}"
        access_token = "load-" + secrets.token_hex(16)
        tokens[access_token] = mp_user
        empresas.append(row(empresa_id, new_id(), f"Empresa Carga {e} Ltda", f"Carga {e}",
                            f"{9000000000000 + e:014d}", f"carga{e}@example.invalid", True,
                            "@now", "@now", "#169DFF", "#62C8FF", "#00D084"))
        contas.append(row(mp_conta_id, empresa_id, access_token, secrets.token_hex(16), mp_user,
                          "ACTIVE", "@now", "Bearer", False, "@now", "2099-01-01 00:00:00", "@now", "@now"))
        ativas.append(row(mp_user, empresa_id, mp_conta_id, "@now"))

        catalog = []
        for p in range(args.products):
            produto_id = new_id()
            price = round(rng.uniform(3.5, 39.9), 1)
            barcode = f"{7890000000000 + barcode_cursor}"
            barcode_cursor += 1
            produtos.append(row(produto_id, empresa_id, f"SKU-{e}-{p}", f"Produto {e}-{p}", "Carga",
                                price, "ALIMENTOS", "UN", True, "@now", "@now"))
            barcodes.append(row(new_id(), empresa_id, produto_id, barcode, "EAN13", True, True, "@now", "@now"))
            catalog.append({"productId": produto_id, "price": price, "barcode": barcode})

        for c in range(condos_per_empresa[e]):
            condominio_id, endereco_id = new_id(), new_id()
            enderecos.append(row(endereco_id, empresa_id, "Rua Carga", str(c), "Centro",
                                 "Salvador", "BA", "40000-000", "@now", "@now"))
            condominios.append(row(condominio_id, empresa_id, endereco_id, f"Condominio {e}-{c}",
                                   f"{8000000000000 + condo_cursor:014d}", True, "@now", "@now"))
            for item in catalog:
                estoques.append(row(new_id(), empresa_id, condominio_id, item["productId"],
                                    INITIAL_STOCK, True, 0, "@now", "@now"))

            for t in range(terminals_per_condo[condo_cursor]):
                terminal_id = new_id()
                point = f"POINT-LOAD-{terminal_cursor:06d}"
                credential = "tdc_load_" + secrets.token_urlsafe(32)
                credential_hash = hashlib.sha256(credential.encode()).hexdigest()
                terminais.append(row(terminal_id, condominio_id, f"Terminal {terminal_cursor}",
                                     f"TERM-{terminal_cursor:06d}", f"SERIAL-LOAD-{terminal_cursor:06d}",
                                     f"02:{(terminal_cursor >> 16) & 255:02x}:{(terminal_cursor >> 8) & 255:02x}:"
                                     f"{terminal_cursor & 255:02x}:00:01",
                                     "127.0.0.1", "load", point, True, "OFFLINE", "ACTIVE",
                                     credential_hash, 1, "@now", "@now", "@now"))
                bindings.append(row(new_id(), empresa_id, terminal_id, mp_conta_id, point,
                                    "ACTIVE", "@now", "@now", "@now"))

                count = rng.choices(sizes, size_weights)[0]
                chosen = rng.sample(catalog[1:], count)
                # Produto "quente" disputado por todos os Terminais do condomínio; a ordem
                # embaralhada mantém a chance real de deadlock entre reservas.
                if rng.random() < HOT_PRODUCT_SHARE:
                    chosen[0] = catalog[0]
                    rng.shuffle(chosen)
                items = [{**item, "quantity": rng.randint(1, 3)} for item in chosen]
                scenario = rng.choices(outcomes, shares)[0]
                points[point] = {"mpUser": mp_user, "scenario": scenario}
                plan.append({
                    "terminalId": terminal_id, "credential": credential, "point": point,
                    "empresaId": empresa_id, "condominioId": condominio_id, "scenario": scenario,
                    "doubleSubmit": rng.random() < DOUBLE_SUBMIT_SHARE, "items": items,
                })
                terminal_cursor += 1
            condo_cursor += 1

    sql = args.out / "fixtures.sql"
    with sql.open("w") as out:
        out.write("SET @now = UTC_TIMESTAMP(6);\nSET autocommit=0;\n")
        insert(out, "empresa", ("id", "tenant_id", "razao_social", "nome_fantasia", "cnpj", "email", "ativo",
                                "created_at", "updated_at", "cor_principal", "cor_secundaria", "cor_destaque"), empresas)
        insert(out, "endereco", ("id", "empresa_id", "rua", "numero", "bairro", "cidade", "estado", "cep",
                                 "created_at", "updated_at"), enderecos)
        insert(out, "condominio", ("id", "empresa_id", "endereco_id", "nome", "cnpj", "ativo",
                                   "created_at", "updated_at"), condominios)
        insert(out, "terminal", ("id", "condominio_id", "nome", "codigo", "serial_number", "mac_address",
                                 "ip_address", "versao_software", "mercado_pago_terminal_id", "ativo", "status",
                                 "lifecycle_state", "device_credential_hash", "device_credential_version",
                                 "device_credential_created_at", "created_at", "updated_at"), terminais)
        insert(out, "produto", ("id", "empresa_id", "codigo_interno", "nome", "descricao", "preco_venda",
                                "categoria", "unidade_medida", "ativo", "created_at", "updated_at"), produtos)
        insert(out, "produto_codigo_barras", ("id", "empresa_id", "produto_id", "codigo_barras", "tipo", "principal",
                                              "ativo", "created_at", "updated_at"), barcodes)
        insert(out, "estoque_condominio", ("id", "empresa_id", "condominio_id", "produto_id", "quantidade", "ativo",
                                           "lock_version", "created_at", "updated_at"), estoques)
        insert(out, "mercado_pago_conta", ("id", "empresa_id", "access_token", "refresh_token", "mp_user_id", "status",
                                           "linked_at", "token_type", "live_mode", "token_created_at",
                                           "token_expires_at", "created_at", "updated_at"), contas)
        insert(out, "mercado_pago_conta_ativa", ("mp_user_id", "empresa_id", "mercado_pago_conta_id", "created_at"), ativas)
        insert(out, "terminal_point_binding", ("id", "empresa_id", "terminal_id", "mercado_pago_conta_id",
                                               "mercado_pago_terminal_id", "status", "linked_at",
                                               "created_at", "updated_at"), bindings)
        out.write("COMMIT;\n")

    (args.out / "plan.json").write_text(json.dumps(plan))
    (args.out / "stub_plan.json").write_text(json.dumps({"tokens": tokens, "points": points}))
    (args.out / "plan.json").chmod(0o600)
    (args.out / "stub_plan.json").chmod(0o600)
    print(json.dumps({
        "empresas": len(empresas), "condominios": len(condominios), "terminais": len(terminais),
        "produtos": len(produtos), "estoques": len(estoques),
        "maiorEmpresaCondominios": max(condos_per_empresa), "menorEmpresaCondominios": min(condos_per_empresa),
        "cenarios": {name: sum(1 for t in plan if t["scenario"] == name) for name in outcomes},
        "duploEnvio": sum(1 for t in plan if t["doubleSubmit"]),
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()

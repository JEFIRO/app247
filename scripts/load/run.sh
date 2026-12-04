#!/usr/bin/env bash
# Simulação de carga isolada: nada aqui usa .env nem alcança Mercado Pago, SMTP ou OCI.
#   ./scripts/load/run.sh up      sobe MySQL/Redis/backend/stub e carrega a massa
#   ./scripts/load/run.sh load    dispara as compras e verifica os invariantes
#   ./scripts/load/run.sh down    derruba tudo e apaga o volume
# Variáveis: LOAD_RUN_DIR, LOAD_JAR, LOAD_PYTHON, TERMINALS, EMPRESAS, CONDOMINIOS, RAMP,
# LOAD_XMX. Configuração de pool/threads do backend fica no default, como em produção.
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
HERE="$ROOT_DIR/scripts/load"
export LOAD_COMPOSE_FILE="$HERE/docker-compose.load.yml"
RUN_DIR=${LOAD_RUN_DIR:-"$ROOT_DIR/target/load"}
JAR=${LOAD_JAR:-"$ROOT_DIR/target/app247-0.0.1-SNAPSHOT.jar"}
PYTHON=${LOAD_PYTHON:-"$RUN_DIR/venv/bin/python"}
API_PORT=${LOAD_API_PORT:-48080}
STUB_PORT=${LOAD_STUB_PORT:-49091}
API_URL="http://127.0.0.1:$API_PORT"
STUB_URL="http://127.0.0.1:$STUB_PORT"
SECRETS="$RUN_DIR/secrets.env"
# Default do Terminal Python: config/settings.py (PAYMENT_READ_TIMEOUT_SECONDS).
TERMINAL_READ_TIMEOUT=${TERMINAL_READ_TIMEOUT:-20}

compose() { docker compose -f "$LOAD_COMPOSE_FILE" "$@"; }

load_secrets() { set -a; source "$SECRETS"; set +a; }

up() {
  [[ -f "$JAR" ]] || { echo "Jar não encontrado: $JAR (rode ./mvnw package -DskipTests)" >&2; exit 1; }
  mkdir -p "$RUN_DIR"
  if [[ ! -f "$SECRETS" ]]; then
    ( umask 077; cat >"$SECRETS" <<EOF
LOAD_DB_PASSWORD=$(openssl rand -hex 18)
LOAD_DB_ROOT_PASSWORD=$(openssl rand -hex 18)
LOAD_JWT=$(openssl rand -hex 32)
LOAD_IDENTITY_HASH_SECRET=$(openssl rand -hex 32)
LOAD_MP_WEBHOOK_SECRET=$(openssl rand -hex 32)
EOF
    )
  fi
  load_secrets
  [[ -x "$PYTHON" ]] || { python3 -m venv "$RUN_DIR/venv"; "$RUN_DIR/venv/bin/pip" install -q aiohttp; }

  compose up -d --wait
  echo "[LOAD] subindo backend"
  ( cd "$RUN_DIR" && exec env -i PATH="$PATH" HOME="$HOME" \
      SPRING_PROFILES_ACTIVE=prod PORT="$API_PORT" \
      DB_URL="jdbc:mysql://127.0.0.1:${LOAD_MYSQL_PORT:-43306}/app247_load?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true" \
      DB_USERNAME=app247_load DB_PASSWORD="$LOAD_DB_PASSWORD" \
      REDIS_HOST=127.0.0.1 REDIS_PORT="${LOAD_REDIS_PORT:-46379}" \
      JWT="$LOAD_JWT" IDENTITY_HASH_SECRET="$LOAD_IDENTITY_HASH_SECRET" \
      MP_API_BASE_URL="$STUB_URL" MP_WEBHOOK_SECRET="$LOAD_MP_WEBHOOK_SECRET" \
      MP_TOKEN_REFRESH_ENABLED=false TEST_ENDPOINTS_ENABLED=false \
      SMTP_HOST=127.0.0.1 SMTP_PORT=1 COMPROVANTE_SERVICE_URL=http://127.0.0.1:1 \
      MANAGEMENT_HEALTH_MAIL_ENABLED=false \
      WEBSOCKET_ALLOWED_ORIGINS="$API_URL" \
      nohup java "-Xmx${LOAD_XMX:-2g}" -XX:+ExitOnOutOfMemoryError -jar "$JAR" \
      >"$RUN_DIR/backend.log" 2>&1 </dev/null & echo $! >"$RUN_DIR/backend.pid" )
  for _ in $(seq 1 180); do
    curl -fsS --max-time 2 "$API_URL/" >/dev/null 2>&1 && break
    sleep 1
  done
  curl -fsS --max-time 10 "$API_URL/actuator/health" | grep -q '"status":"UP"' \
    || { echo "[LOAD] backend não ficou UP" >&2; tail -n 40 "$RUN_DIR/backend.log" >&2; exit 1; }

  "$PYTHON" "$HERE/gen_fixtures.py" --out "$RUN_DIR" --terminals "${TERMINALS:-10000}" \
    --empresas "${EMPRESAS:-25}" --condominios "${CONDOMINIOS:-1000}"
  compose exec -T mysql-load mysql -uroot -p"$LOAD_DB_ROOT_PASSWORD" app247_load <"$RUN_DIR/fixtures.sql"

  ( cd "$RUN_DIR" && exec env LOAD_MP_WEBHOOK_SECRET="$LOAD_MP_WEBHOOK_SECRET" \
      nohup "$PYTHON" "$HERE/mp_stub.py" --plan "$RUN_DIR/stub_plan.json" --port "$STUB_PORT" \
      --backend "$API_URL" >"$RUN_DIR/stub.log" 2>&1 </dev/null & echo $! >"$RUN_DIR/stub.pid" )
  for _ in $(seq 1 20); do
    curl -fsS --max-time 2 "$STUB_URL/health" >/dev/null 2>&1 && break
    sleep 0.5
  done
  echo "[LOAD] ambiente pronto em $RUN_DIR"
}

monitor() {
  local pid mysql_status
  pid=$(<"$RUN_DIR/backend.pid")
  echo "ts,mp_queue,mp_dlq,mysql_threads_running,mysql_connected,row_lock_waits,deadlocks,java_cpu,java_rss_mb,load1" \
    >"$RUN_DIR/monitor.csv"
  while kill -0 "$pid" 2>/dev/null; do
    mysql_status=$(compose exec -T mysql-load mysql -N -B -uroot -p"$LOAD_DB_ROOT_PASSWORD" -e \
      "SELECT MAX(IF(VARIABLE_NAME='Threads_running',VARIABLE_VALUE,NULL)),MAX(IF(VARIABLE_NAME='Threads_connected',VARIABLE_VALUE,NULL)),MAX(IF(VARIABLE_NAME='Innodb_row_lock_waits',VARIABLE_VALUE,NULL)) FROM performance_schema.global_status; SELECT COUNT FROM information_schema.INNODB_METRICS WHERE NAME='lock_deadlocks';" \
      2>/dev/null | tr '\t\n' ',,') || mysql_status=",,,,"
    printf '%s,%s,%s,%s%s,%s\n' "$(date +%s)" \
      "$(compose exec -T redis-load redis-cli LLEN mp_queue | tr -d '\r')" \
      "$(compose exec -T redis-load redis-cli LLEN mp_queue:dlq | tr -d '\r')" \
      "$mysql_status" "$(ps -o %cpu=,rss= -p "$pid" | awk '{printf "%s,%d", $1, $2/1024}')" \
      "$(cut -d' ' -f1 /proc/loadavg)" >>"$RUN_DIR/monitor.csv"
    sleep 5
  done
}

# Amostra quem espera e quem segura lock de linha; holder sem blocking_query está ocioso em transação.
lockwatch() {
  local pid
  pid=$(<"$RUN_DIR/backend.pid")
  while kill -0 "$pid" 2>/dev/null; do
    { date +'# %T'
      compose exec -T mysql-load mysql -N -B -uroot -p"$LOAD_DB_ROOT_PASSWORD" -e \
        "SELECT wait_age_secs, locked_table, waiting_lock_mode, blocking_lock_mode, blocking_pid, blocking_trx_age, blocking_trx_rows_modified, LEFT(REPLACE(waiting_query,'\n',' '),70), LEFT(REPLACE(IFNULL(blocking_query,'OCIOSO-EM-TRANSACAO'),'\n',' '),70) FROM sys.innodb_lock_waits ORDER BY wait_age_secs DESC LIMIT 40;" \
        2>/dev/null
    } >>"$RUN_DIR/locks.log"
    sleep 3
  done
}

load() {
  load_secrets
  monitor >/dev/null 2>&1 & MONITOR_PID=$!
  lockwatch >/dev/null 2>&1 & LOCKWATCH_PID=$!
  trap 'kill "$MONITOR_PID" "$LOCKWATCH_PID" 2>/dev/null || true' EXIT
  "$PYTHON" "$HERE/simulate.py" --base "$API_URL" --plan "$RUN_DIR/plan.json" \
    --out "$RUN_DIR/simulation.json" --ramp "${RAMP:-1}" --read-timeout "$TERMINAL_READ_TIMEOUT" \
    ${LIMIT:+--limit "$LIMIT"} ${DEADLINE:+--deadline "$DEADLINE"} | tee "$RUN_DIR/simulation.log"
  sleep "${SETTLE_SECONDS:-5}"
  "$PYTHON" "$HERE/verify.py" --stub "$STUB_URL" --simulation "$RUN_DIR/simulation.json" \
    --plan "$RUN_DIR/plan.json" --out "$RUN_DIR/verify.json"
}

down() {
  for name in backend stub; do
    if [[ -f "$RUN_DIR/$name.pid" ]]; then
      kill "$(<"$RUN_DIR/$name.pid")" 2>/dev/null || true
      rm -f "$RUN_DIR/$name.pid"
    fi
  done
  [[ -f "$SECRETS" ]] && load_secrets
  LOAD_DB_PASSWORD=${LOAD_DB_PASSWORD:-x} LOAD_DB_ROOT_PASSWORD=${LOAD_DB_ROOT_PASSWORD:-x} \
    docker compose -f "$LOAD_COMPOSE_FILE" down -v --remove-orphans
  rm -f "$SECRETS" "$RUN_DIR/plan.json" "$RUN_DIR/stub_plan.json" "$RUN_DIR/fixtures.sql"
}

case "${1:-}" in
  up) up ;;
  load) load ;;
  down) down ;;
  *) echo "uso: $0 up|load|down" >&2; exit 2 ;;
esac

#!/usr/bin/env sh
# ---------------------------------------------------------------------------
#  SpendWise — запуск однією командою (macOS / Linux)
#
#    ./start.sh             зібрати (за потреби) і запустити на http://localhost:8080
#    ./start.sh --rebuild   примусово перезібрати бекенд і фронтенд
#    ./start.sh --test      запустити всі автотести (unit + інтеграційні TC-01..TC-08)
#    ./start.sh --docker    запустити в Docker разом із PostgreSQL (docker compose)
#    ./start.sh --reset     видалити локальну базу (./data) і створити демо-дані заново
#
#  Змінні середовища: PORT (за замовч. 8080), JAVA_OPTS, SEED_DEMO=false, SMTP_HOST ...
#  Потрібно лише JDK 17+. Maven, Node.js і всі залежності завантажаться автоматично
#  (перший запуск — кілька хвилин, далі — секунди).
# ---------------------------------------------------------------------------
set -eu

cd "$(dirname "$0")"
ROOT=$(pwd)
JAR="$ROOT/target/spendwise.jar"
PORT="${PORT:-8080}"
MODE="run"
REBUILD=0

for arg in "$@"; do
  case "$arg" in
    --rebuild) REBUILD=1 ;;
    --test) MODE="test" ;;
    --docker) MODE="docker" ;;
    --reset) rm -rf "$ROOT/data"; echo "• Локальну базу видалено — демо-дані буде створено заново." ;;
    -h|--help) sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Невідомий параметр: $arg (див. ./start.sh --help)"; exit 2 ;;
  esac
done

bold() { printf '\033[1m%s\033[0m\n' "$1"; }
info() { printf '\033[36m•\033[0m %s\n' "$1"; }
fail() { printf '\033[31m✗ %s\033[0m\n' "$1" >&2; exit 1; }

# ---------------------------------------------------------------- Docker-режим
if [ "$MODE" = "docker" ]; then
  command -v docker >/dev/null 2>&1 || fail "Docker не знайдено. Встановіть Docker Desktop або запускайте без --docker."
  bold "▶ SpendWise у Docker (PostgreSQL + застосунок)"
  exec docker compose up --build
fi

# ---------------------------------------------------------------- Перевірка Java
find_java() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then echo "$JAVA_HOME/bin/java"; return; fi
  if command -v java >/dev/null 2>&1; then command -v java; return; fi
  # macOS: java_home знає про встановлені JDK, навіть якщо їх немає в PATH
  if [ -x /usr/libexec/java_home ] && JH=$(/usr/libexec/java_home -v 17+ 2>/dev/null); then echo "$JH/bin/java"; return; fi
  echo ""
}
JAVA=$(find_java)
if [ -z "$JAVA" ]; then
  fail "Не знайдено Java. Встановіть JDK 17 або новіший (наприклад, https://adoptium.net) і повторіть.
   Або запустіть у Docker: ./start.sh --docker"
fi
JAVA_VER=$("$JAVA" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
JAVA_MAJOR=$(echo "$JAVA_VER" | awk -F. '{ if ($1 == "1") print $2; else print $1 }')
case "$JAVA_MAJOR" in ''|*[!0-9]*) JAVA_MAJOR=0 ;; esac
if [ "$JAVA_MAJOR" -lt 17 ]; then
  fail "Потрібна Java 17+, а знайдено $JAVA_VER ($JAVA). Встановіть новіший JDK або задайте JAVA_HOME."
fi
# Maven Wrapper використовує JAVA_HOME — вказуємо на ту ж Java
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_REAL=$(cd "$(dirname "$JAVA")" && pwd -P)/$(basename "$JAVA")
  if command -v readlink >/dev/null 2>&1; then
    while [ -L "$JAVA_REAL" ]; do
      LINK=$(readlink "$JAVA_REAL")
      case "$LINK" in /*) JAVA_REAL="$LINK" ;; *) JAVA_REAL="$(dirname "$JAVA_REAL")/$LINK" ;; esac
    done
  fi
  JAVA_HOME=$(cd "$(dirname "$JAVA_REAL")/.." && pwd -P)
  export JAVA_HOME
fi
info "Java $JAVA_VER"
chmod +x "$ROOT/mvnw" 2>/dev/null || true

# ---------------------------------------------------------------- Тести
if [ "$MODE" = "test" ]; then
  bold "▶ Запуск автотестів"
  exec "$ROOT/mvnw" -B -Dskip.frontend=true test
fi

# ---------------------------------------------------------------- Збірка (лише якщо щось змінилося)
needs_build() {
  [ "$REBUILD" = "1" ] && return 0
  [ -f "$JAR" ] || return 0
  CHANGED=$(find "$ROOT/pom.xml" "$ROOT/src/main" "$ROOT/frontend/src" "$ROOT/frontend/index.html" \
    "$ROOT/frontend/package.json" "$ROOT/frontend/vite.config.ts" -newer "$JAR" -type f 2>/dev/null | head -n 1)
  [ -n "$CHANGED" ]
}

if needs_build; then
  bold "▶ Збірка SpendWise (бекенд Java + фронтенд React)…"
  info "Перший запуск завантажує Maven, Node.js і залежності — це може зайняти кілька хвилин."
  "$ROOT/mvnw" -B -q -DskipTests package || fail "Збірка не вдалася — див. повідомлення вище."
else
  info "Збірка актуальна (./start.sh --rebuild — щоб перезібрати)"
fi

# ---------------------------------------------------------------- Запуск
if command -v lsof >/dev/null 2>&1 && lsof -iTCP:"$PORT" -sTCP:LISTEN >/dev/null 2>&1; then
  fail "Порт $PORT уже зайнятий. Зупиніть інший процес або запустіть так: PORT=8081 ./start.sh"
fi

URL="http://localhost:$PORT"
bold "▶ Запуск сервера на $URL"
# shellcheck disable=SC2086
"$JAVA" ${JAVA_OPTS:-} -Dserver.port="$PORT" -jar "$JAR" &
APP_PID=$!
trap 'kill $APP_PID 2>/dev/null; wait $APP_PID 2>/dev/null; exit 0' INT TERM

# Очікуємо готовності й відкриваємо браузер
i=0
until curl -fs "$URL/api/health" >/dev/null 2>&1; do
  i=$((i + 1))
  if ! kill -0 "$APP_PID" 2>/dev/null; then fail "Сервер завершився з помилкою — див. журнал вище."; fi
  [ $i -gt 180 ] && break
  sleep 1
done

cat <<EOF

  ┌──────────────────────────────────────────────────────────────┐
     SpendWise запущено:  $URL

     Демо-акаунти (пароль Demo1234!):
       andriana@spendwise.demo   andrii@spendwise.demo
       lev@spendwise.demo        maria@spendwise.demo
     Адміністратор:  admin@spendwise.demo / Admin1234!

     Тестова пошта (листи підтвердження, запрошення): $URL/mailbox
     API-документація (Swagger):                      $URL/swagger-ui.html

     Зупинити: Ctrl+C
  └──────────────────────────────────────────────────────────────┘

EOF

if [ "${NO_BROWSER:-}" != "1" ]; then
  if command -v open >/dev/null 2>&1; then open "$URL" >/dev/null 2>&1 || true
  elif command -v xdg-open >/dev/null 2>&1; then xdg-open "$URL" >/dev/null 2>&1 || true
  fi
fi

wait $APP_PID

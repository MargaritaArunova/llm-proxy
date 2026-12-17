#!/usr/bin/env bash
# Установка llm-proxy на чистую Astra Linux Special Edition без доступа в интернет.
# Комплект поставки: llm-proxy.jar, каталог jre/, каталог deploy/.
set -euo pipefail

APP_DIR="${APP_DIR:-/opt/llm-proxy}"
DATA_DIR="${DATA_DIR:-/var/lib/llm-proxy}"
LOG_DIR="${LOG_DIR:-/var/log/llm-proxy}"
ENV_DIR="${ENV_DIR:-/etc/llm-proxy}"
SYSTEMD_DIR="${SYSTEMD_DIR:-/etc/systemd/system}"
SERVICE_NAME="llm-proxy"
SERVICE_USER="${SERVICE_USER:-llmproxy}"
SERVICE_GROUP="${SERVICE_GROUP:-llmproxy}"
ROOT_USER="${ROOT_USER:-root}"
ROOT_GROUP="${ROOT_GROUP:-root}"
SKIP_ROOT_CHECK="${SKIP_ROOT_CHECK:-0}"
SKIP_USER_CREATE="${SKIP_USER_CREATE:-0}"
SKIP_SYSTEMCTL="${SKIP_SYSTEMCTL:-0}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUNDLE_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
JAR_SRC="$BUNDLE_DIR/llm-proxy.jar"
JRE_SRC="$BUNDLE_DIR/jre"
ENV_TARGET="$ENV_DIR/llm-proxy.env"
UNIT_TARGET="$SYSTEMD_DIR/$SERVICE_NAME.service"

fail() {
    echo "Ошибка: $*" >&2
    exit 1
}

if [ "$SKIP_ROOT_CHECK" != "1" ] && [ "$(id -u)" -ne 0 ]; then
    fail "установка выполняется от root (sudo ./install.sh)"
fi
[ -f "$JAR_SRC" ] || fail "не найден $JAR_SRC"
[ -x "$JRE_SRC/bin/java" ] || fail "не найден вложенный JRE: $JRE_SRC/bin/java"
[ -f "$SCRIPT_DIR/llm-proxy.service" ] || fail "не найден llm-proxy.service"
[ -f "$SCRIPT_DIR/llm-proxy.env.example" ] || fail "не найден llm-proxy.env.example"

echo "[1/6] Учётная запись службы"
if [ "$SKIP_USER_CREATE" = "1" ]; then
    id -u "$SERVICE_USER" >/dev/null 2>&1 || fail "пользователь $SERVICE_USER не существует"
else
    if ! getent group "$SERVICE_GROUP" >/dev/null; then
        groupadd --system "$SERVICE_GROUP"
    fi
    if ! id -u "$SERVICE_USER" >/dev/null 2>&1; then
        NOLOGIN="$(command -v nologin || echo /bin/false)"
        useradd --system --gid "$SERVICE_GROUP" --home-dir "$DATA_DIR" \
            --no-create-home --shell "$NOLOGIN" "$SERVICE_USER"
    fi
fi

echo "[2/6] Каталоги и файлы приложения"
install -d -m 0755 -o "$ROOT_USER" -g "$ROOT_GROUP" "$APP_DIR"
install -d -m 0750 -o "$SERVICE_USER" -g "$SERVICE_GROUP" "$DATA_DIR"
install -d -m 0750 -o "$SERVICE_USER" -g "$SERVICE_GROUP" "$LOG_DIR"
install -d -m 0750 -o "$ROOT_USER" -g "$SERVICE_GROUP" "$ENV_DIR"
install -d -m 0755 -o "$ROOT_USER" -g "$ROOT_GROUP" "$SYSTEMD_DIR"

install -m 0644 -o "$ROOT_USER" -g "$ROOT_GROUP" "$JAR_SRC" "$APP_DIR/llm-proxy.jar"
rm -rf "${APP_DIR:?}/jre"
cp -a "$JRE_SRC" "$APP_DIR/jre"
chown -R "$ROOT_USER":"$ROOT_GROUP" "$APP_DIR/jre"
chmod -R go-w "$APP_DIR/jre"
if [ -f "$BUNDLE_DIR/README.md" ]; then
    install -m 0644 -o "$ROOT_USER" -g "$ROOT_GROUP" "$BUNDLE_DIR/README.md" "$APP_DIR/README.md"
fi

echo "[3/6] Конфигурация службы"
if [ ! -f "$ENV_TARGET" ]; then
    install -m 0640 -o "$ROOT_USER" -g "$SERVICE_GROUP" \
        "$SCRIPT_DIR/llm-proxy.env.example" "$ENV_TARGET"
    echo "    создан $ENV_TARGET (задайте LLM_UPSTREAM_URL и LLM_UPSTREAM_API_KEY)"
else
    chown "$ROOT_USER":"$SERVICE_GROUP" "$ENV_TARGET"
    chmod 0640 "$ENV_TARGET"
    echo "    существующий $ENV_TARGET сохранён"
fi

install -m 0644 -o "$ROOT_USER" -g "$ROOT_GROUP" \
    "$SCRIPT_DIR/llm-proxy.service" "$UNIT_TARGET"

run_as_service() {
    if [ "$(id -u)" -eq 0 ] && command -v runuser >/dev/null 2>&1; then
        runuser -u "$SERVICE_USER" -- "$@"
    else
        local quoted
        quoted="$(printf '%q ' "$@")"
        su -s /bin/sh -c "$quoted" "$SERVICE_USER"
    fi
}

echo "[4/6] Инициализация схемы БД"
if [ "$SKIP_SYSTEMCTL" != "1" ]; then
    systemctl stop "$SERVICE_NAME" >/dev/null 2>&1 || true
    systemctl daemon-reload
    run_as_service "$APP_DIR/jre/bin/java" -jar "$APP_DIR/llm-proxy.jar" \
        init-db --db "$DATA_DIR/llm_proxy"
else
    echo "    пропущено (SKIP_SYSTEMCTL=1)"
fi

echo "[5/6] Запуск службы"
if [ "$SKIP_SYSTEMCTL" != "1" ]; then
    systemctl enable "$SERVICE_NAME" >/dev/null
    systemctl restart "$SERVICE_NAME"
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        if systemctl is-active --quiet "$SERVICE_NAME"; then
            break
        fi
        sleep 1
    done
    systemctl --no-pager --full status "$SERVICE_NAME" || true
else
    echo "    пропущено (SKIP_SYSTEMCTL=1)"
fi

echo "[6/6] Проверка установки"
PORT="$(awk -F= '/^LLM_PROXY_PORT=/{print $2}' "$ENV_TARGET" 2>/dev/null | tail -n 1 | tr -d '\"')"
PORT="${PORT:-8080}"
if [ "$SKIP_SYSTEMCTL" != "1" ]; then
    MAIN_PID="$(systemctl show -p MainPID --value "$SERVICE_NAME" 2>/dev/null || echo 0)"
    if [ "${MAIN_PID:-0}" != "0" ] && [ -n "${MAIN_PID:-}" ]; then
        echo "    процесс службы: пользователь $(ps -o user= -p "$MAIN_PID" | tr -d ' '), pid $MAIN_PID"
    fi
    if command -v ss >/dev/null 2>&1; then
        echo "    слушающие порты службы:"
        ss -ltnp 2>/dev/null | grep -E "(:|\\.)${PORT}([[:space:]]|$)" || true
    fi
    if command -v curl >/dev/null 2>&1; then
        if curl -fsS --max-time 3 "http://127.0.0.1:${PORT}/healthz"; then
            echo
        else
            echo "    healthz пока не отвечает; проверьте journalctl -u $SERVICE_NAME"
        fi
    fi
fi

cat <<EOF

Установка завершена.
Порядок работы:
  1. Отредактируйте $ENV_TARGET (URL и ключ корпоративной LLM).
  2. Для выпуска токенов при остановленной службе:
     systemctl stop $SERVICE_NAME
     runuser -u $SERVICE_USER -- $APP_DIR/jre/bin/java -jar $APP_DIR/llm-proxy.jar \\
       create-account --login <login> --role <developer|analyst> --db $DATA_DIR/llm_proxy
     systemctl start $SERVICE_NAME
  3. Журнал: journalctl -u $SERVICE_NAME или $LOG_DIR/llm-proxy.log.
EOF

#!/usr/bin/env bash
# Удаление llm-proxy со стенда. По умолчанию данные и конфигурация сохраняются.
# Запуск с --purge удаляет также БД, журналы и конфигурацию.
set -euo pipefail

SERVICE_NAME="llm-proxy"
APP_DIR="/opt/llm-proxy"
DATA_DIR="/var/lib/llm-proxy"
LOG_DIR="/var/log/llm-proxy"
ENV_DIR="/etc/llm-proxy"
SYSTEMD_DIR="/etc/systemd/system"
PURGE=0

for arg in "$@"; do
    case "$arg" in
        --purge) PURGE=1 ;;
        *) echo "Неизвестный аргумент: $arg" >&2; exit 2 ;;
    esac
done

if [ "$(id -u)" -ne 0 ]; then
    echo "Ошибка: запуск от root (sudo ./uninstall.sh)" >&2
    exit 1
fi

systemctl disable --now "$SERVICE_NAME" >/dev/null 2>&1 || true
rm -f "$SYSTEMD_DIR/$SERVICE_NAME.service"
systemctl daemon-reload
rm -rf "${APP_DIR:?}"

if [ "$PURGE" = "1" ]; then
    rm -rf "${DATA_DIR:?}" "${LOG_DIR:?}" "${ENV_DIR:?}"
    if id -u llmproxy >/dev/null 2>&1; then
        userdel llmproxy >/dev/null 2>&1 || true
    fi
    if getent group llmproxy >/dev/null; then
        groupdel llmproxy >/dev/null 2>&1 || true
    fi
    echo "Служба, приложение, данные, журналы и конфигурация удалены."
else
    echo "Служба и приложение удалены. Данные ($DATA_DIR), журналы ($LOG_DIR) и конфигурация ($ENV_DIR) сохранены."
fi

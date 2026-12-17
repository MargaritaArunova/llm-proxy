#!/usr/bin/env python3
"""
Заглушка LLM-сервиса для ручного тестирования llm-proxy.

Поведение управляется переменными окружения:
  STUB_PORT        — порт (по умолчанию 11434)
  STUB_MODE        — режим ответа:
                       ok           — валидный ответ (по умолчанию)
                       http_error   — HTTP 500 без тела
                       bad_response — HTTP 200 с некорректным JSON
                       no_tokens    — HTTP 200 без поля usage
                       delay        — задержка STUB_DELAY_S секунд перед ответом
  STUB_DELAY_S     — задержка в секундах (используется в режиме delay, по умолчанию 15)
  STUB_TOKENS_IN   — prompt_tokens в ответе (по умолчанию 42)
  STUB_TOKENS_OUT  — completion_tokens в ответе (по умолчанию 128)

Примеры запуска:
  python3 scripts/llm-stub.py
  STUB_MODE=http_error python3 scripts/llm-stub.py
  STUB_MODE=delay STUB_DELAY_S=20 python3 scripts/llm-stub.py

Ожидаемый запрос от llm-proxy (POST /complete):
  {"model": "...", "prompt": "...", "max_tokens": <int>}

Возвращаемый ответ (режим ok):
  {"content": "...", "usage": {"prompt_tokens": N, "completion_tokens": M}}

Промпт не логируется и не сохраняется.
"""

import http.server
import json
import logging
import os
import sys
import time

PORT        = int(os.environ.get("STUB_PORT", "11434"))
MODE        = os.environ.get("STUB_MODE", "ok").lower()
DELAY_S     = float(os.environ.get("STUB_DELAY_S", "15"))
TOKENS_IN   = int(os.environ.get("STUB_TOKENS_IN", "42"))
TOKENS_OUT  = int(os.environ.get("STUB_TOKENS_OUT", "128"))

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [stub] %(levelname)s %(message)s",
    datefmt="%Y-%m-%dT%H:%M:%S",
    stream=sys.stdout,
)
log = logging.getLogger("llm-stub")


class StubHandler(http.server.BaseHTTPRequestHandler):

    def log_message(self, fmt, *args):
        pass  # подавляем стандартный лог BaseHTTPServer

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length) if length else b""

        try:
            body = json.loads(raw)
            model = body.get("model", "<не указана>")
        except Exception:
            model = "<ошибка парсинга>"

        # промпт намеренно не логируется
        log.info("запрос: path=%s model=%s mode=%s", self.path, model, MODE)

        if MODE == "http_error":
            self._reply(500, "text/plain", b"Internal Server Error")

        elif MODE == "bad_response":
            self._reply(200, "application/json", b"not-valid-json")

        elif MODE == "no_tokens":
            payload = json.dumps({"content": "ответ без usage"}).encode()
            self._reply(200, "application/json", payload)

        elif MODE == "delay":
            log.info("задержка %.1f с перед ответом", DELAY_S)
            time.sleep(DELAY_S)
            self._ok(model)

        else:
            self._ok(model)

    def _ok(self, model: str):
        payload = json.dumps({
            "content": f"Заглушка LLM-сервиса. Модель: {model}.",
            "usage": {
                "prompt_tokens": TOKENS_IN,
                "completion_tokens": TOKENS_OUT,
            },
        }).encode()
        self._reply(200, "application/json", payload)
        log.info("ответ: prompt_tokens=%d completion_tokens=%d", TOKENS_IN, TOKENS_OUT)

    def _reply(self, status: int, content_type: str, body: bytes):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    log.info("заглушка LLM запущена: порт=%d режим=%s", PORT, MODE)
    if MODE == "delay":
        log.info("задержка ответа: %.1f с (LLM_UPSTREAM_TIMEOUT_S у прокси должен быть меньше)", DELAY_S)

    server = http.server.HTTPServer(("0.0.0.0", PORT), StubHandler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        log.info("остановка заглушки")

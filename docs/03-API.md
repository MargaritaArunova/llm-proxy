# Описание API

**Сервис:** llm-proxy, версия 1.0.0  
**Базовый URL на стенде:** `http://127.0.0.1:8080` (порт и адрес задаются `LLM_PROXY_BIND_HOST`, `LLM_PROXY_PORT`)  
**Формат:** JSON UTF-8, имена полей в `snake_case`  
**Время:** ISO-8601 с часовым поясом (например, `2026-12-16T10:15:30Z`), хранение и фильтрация дат — по UTC  
**Аутентификация:** `Authorization: Bearer <token>` для всех `/api/**`, кроме `GET /healthz`

## 1. Общие правила

- Токены выпускаются CLI `create-account`; открытый токен показывается один раз. В БД хранится только SHA-256 hex.
- Роли: `developer` — `POST/GET /api/v1/requests`, `GET /api/v1/me`; `analyst` — `GET /api/v1/profile/{developerId}`, `GET /api/v1/me`.
- Неактивная учётная запись не проходит аутентификацию (401).
- Для JSON-запросов `POST`/`PUT`/`PATCH` размер тела ограничен **65 536 байт**; превышение — `413 payload_too_large` до разбора и вызова LLM.
- Ошибки возвращаются в едином формате:

```json
{
  "error": {
    "code": "validation_error",
    "message": "Request validation failed"
  }
}
```

Для ошибок upstream добавляется `request_id` (поле `requestId` при null опускается):

```json
{
  "error": {
    "code": "upstream_timeout",
    "message": "upstream request failed"
  },
  "request_id": 42
}
```

Поля `requestId` в прочих ответах об ошибках отсутствуют. Внутренние подробности исключений клиенту не раскрываются; в журнале фиксируется только класс ошибки.

### 1.1. Коды ошибок

| HTTP | `code` | Когда возникает |
| --- | --- | --- |
| 400 | `invalid_json` | Синтаксически некорректный JSON, пустое тело, массив вместо объекта |
| 400 | `invalid_query` | `limit` не целое или вне 1..100 |
| 400 | `invalid_date` | `date_from`/`date_to` не в формате `YYYY-MM-DD` |
| 400 | `invalid_period` | `date_from > date_to` |
| 400 | `invalid_developer_id` | `developerId` не соответствует `^[0-9]{1,18}$` |
| 400 | `target_not_developer` | Аккаунт с указанным ID существует, но его роль не `developer` |
| 401 | `unauthorized` | Нет заголовка/токена, токен неизвестен, аккаунт неактивен |
| 403 | `forbidden` | Роль не имеет права на операцию |
| 404 | `not_found` | Неизвестный маршрут или разработчик не найден |
| 405 | `method_not_allowed` | Неподдерживаемый HTTP-метод маршрута |
| 413 | `payload_too_large` | Тело JSON-запроса больше 65 536 байт |
| 415 | `unsupported_media_type` | `Content-Type` не `application/json` |
| 422 | `validation_error` | Нарушена Bean Validation или тип/структура поля (включая неверные типы JSON) |
| 500 | `internal_error` | Непредвиденная внутренняя ошибка |
| 502 | `upstream_not_configured` | `LLM_UPSTREAM_URL` не задан |
| 502 | `upstream_timeout` | Connect/read таймаут при обращении к LLM |
| 502 | `upstream_unavailable` | Сетевая ошибка/недоступность upstream |
| 502 | `upstream_http_error` | Upstream вернул не-2xx |
| 502 | `upstream_bad_response` | Ответ не разобран или отсутствуют/отрицательны `content`/`usage.*_tokens` |

## 2. Эндпоинты

### 2.1. `GET /healthz`

Без аутентификации. Проверка готовности процесса.

**Ответ 200:**

```json
{"status":"ok"}
```

### 2.2. `GET /api/v1/me`

Любая активная роль.

**Ответ 200:**

```json
{
  "id": 1,
  "login": "dev1",
  "role": "developer"
}
```

Токен и его хеш в ответ не входят.

### 2.3. `POST /api/v1/requests`

Роль: `developer`. Отправляет запрос к корпоративной LLM через прокси и сохраняет только метаданные.

**Заголовки:** `Authorization: Bearer <token>`, `Content-Type: application/json`.

**Тело:**

| Поле | Тип | Обязательность | Правила |
| --- | --- | --- | --- |
| `model` | string | да | непустая строка, ≤ 100 символов, regex `^[A-Za-z0-9._:/-]{1,100}$` |
| `prompt` | string | да | непустая/непробельная строка, ≤ 20 000 символов; не сохраняется |
| `max_tokens` | integer | нет | 1..4096; если не передан, не отправляется в upstream |

Типы строгие: `model: 123`, `max_tokens: "10"`, `max_tokens: 1.5`, `max_tokens: true` дают `422 validation_error`. Строки не приводятся к числам и обратно. Неизвестные маршруты/поля не расширяют контракт; тело больше 65 536 байт даёт 413.

**Пример запроса:**

```http
POST /api/v1/requests HTTP/1.1
Authorization: Bearer <developer-token>
Content-Type: application/json

{
  "model": "corp-llm-7b",
  "prompt": "Объясни, почему тест падает на граничном значении",
  "max_tokens": 512
}
```

**Успех 200:**

```json
{
  "request_id": 15,
  "status": "completed",
  "content": "Ответ модели...",
  "prompt_tokens": 120,
  "completion_tokens": 45
}
```

Строка `llm_requests` переводится в `completed`; сохраняются `model`, `account_id`, токены, `latency_ms`, `created_at`. `prompt` и `content` в БД не записываются.

**Ошибка upstream 502:**

```json
{
  "error": {
    "code": "upstream_timeout",
    "message": "upstream request failed"
  },
  "request_id": 16
}
```

Строка запроса сохраняется в состоянии `failed` с `error_code = upstream_timeout`; токены остаются `null`. При ошибках валидации/аутентификации/авторизации строка не создаётся и upstream не вызывается.

**Ошибки:** 400 `invalid_json`, 401 `unauthorized`, 403 `forbidden`, 413 `payload_too_large`, 415 `unsupported_media_type`, 422 `validation_error`, 500 `internal_error`, 502 `upstream_*`.

### 2.4. `GET /api/v1/requests`

Роль: `developer`. Возвращает последние метаданные **только своих** запросов, без `prompt` и `content`.

**Query-параметры:**

| Параметр | Тип | По умолчанию | Правила |
| --- | --- | --- | --- |
| `limit` | integer | 20 | 1..100; иначе `400 invalid_query` |

**Пример:**

```http
GET /api/v1/requests?limit=20 HTTP/1.1
Authorization: Bearer <developer-token>
```

**Ответ 200:**

```json
{
  "items": [
    {
      "id": 15,
      "model": "corp-llm-7b",
      "status": "completed",
      "prompt_tokens": 120,
      "completion_tokens": 45,
      "latency_ms": 850,
      "error_code": null,
      "created_at": "2026-12-16T10:15:30Z"
    },
    {
      "id": 16,
      "model": "corp-llm-7b",
      "status": "failed",
      "prompt_tokens": null,
      "completion_tokens": null,
      "latency_ms": 10001,
      "error_code": "upstream_timeout",
      "created_at": "2026-12-16T10:20:00Z"
    }
  ]
}
```

Сортировка — по `created_at` по убыванию, затем по `id` по убыванию. Чужие записи недоступны: `account_id` всегда берётся из токена. `items` может быть пустым массивом.

### 2.5. `GET /api/v1/profile/{developerId}`

Роль: `analyst`. Агрегированный профиль разработчика за период.

**Path:** `developerId` — строка `^[0-9]{1,18}$`; иначе `400 invalid_developer_id`.  
**Query:** `date_from`, `date_to` — необязательные даты `YYYY-MM-DD`; иначе `400 invalid_date`; если обе заданы и `date_from > date_to` — `400 invalid_period`. Если аккаунт не найден — `404 not_found`; если найден, но роль не `developer` — `400 target_not_developer`.

**Правило периода:** даты интерпретируются как UTC-день; выбираются записи с `created_at ≥ date_from 00:00 UTC` и `created_at < (date_to + 1) 00:00 UTC`. Один параметр ограничивает только соответствующую границу. Без дат учитываются все записи разработчика.

**Пример:**

```http
GET /api/v1/profile/12?date_from=2026-12-01&date_to=2026-12-16 HTTP/1.1
Authorization: Bearer <analyst-token>
```

**Ответ 200:**

```json
{
  "developer_id": 12,
  "login": "dev1",
  "period": {
    "date_from": "2026-12-01",
    "date_to": "2026-12-16"
  },
  "total_requests": 20,
  "completed_requests": 17,
  "failed_requests": 2,
  "pending_requests": 1,
  "total_prompt_tokens": 2400,
  "total_completion_tokens": 900,
  "avg_latency_ms": 912.35,
  "error_rate": 0.1,
  "by_model": [
    {
      "model": "corp-llm-7b",
      "requests": 14,
      "completed": 12,
      "failed": 2,
      "prompt_tokens": 1600,
      "completion_tokens": 600,
      "avg_latency_ms": 880.0
    },
    {
      "model": "corp-llm-large",
      "requests": 6,
      "completed": 5,
      "failed": 0,
      "prompt_tokens": 800,
      "completion_tokens": 300,
      "avg_latency_ms": 987.83
    }
  ]
}
```

Правила расчёта:

- `total_requests` — все строки за период, включая `pending`, `completed`, `failed`;
- суммы `total_prompt_tokens`/`total_completion_tokens` — `Long`, отсутствующие токены считаются 0;
- `avg_latency_ms` — среднее по всем строкам, округление `HALF_UP` до 2 знаков; при пустом периоде `0.0`;
- `error_rate = failed_requests / total_requests`, округление `HALF_UP` до 4 знаков; при пустом периоде `0.0`;
- `by_model` содержит только модели, встретившиеся в периоде; каждая модель даёт `requests`, `completed`, `failed`, суммы токенов и `avg_latency_ms` (2 знака), список отсортирован по имени модели; `pending` по моделям отдельно не выводится, но входит в `requests`;
- при отсутствии записей возвращаются нулевые счётчики, `avg_latency_ms = 0.0`, `error_rate = 0.0`, `by_model = []`.

### 2.6. Остальные маршруты

- Неизвестный путь под `/` или `/api/**` — `404 not_found`.
- Неподдерживаемый метод известного маршрута — `405 method_not_allowed`.
- Статические ресурсы и веб-интерфейс не отдаются; Swagger UI не является частью контракта версии 1.0.0.

## 3. Контракт с корпоративной LLM (upstream)

Прокси выполняет исходящий `POST` на `LLM_UPSTREAM_URL` (полный URL метода completion), `Content-Type: application/json`. Если `LLM_UPSTREAM_API_KEY` не пуст, добавляется заголовок `Authorization: Bearer <api-key>`.

**Тело запроса к LLM** (поле `max_tokens` передаётся только при наличии):

```json
{
  "model": "corp-llm-7b",
  "prompt": "Объясни, почему тест падает на граничном значении",
  "max_tokens": 512
}
```

**Ожидаемый ответ upstream 2xx:**

```json
{
  "content": "Ответ модели...",
  "usage": {
    "prompt_tokens": 120,
    "completion_tokens": 45
  }
}
```

Правила обработки:

- не-2xx → `upstream_http_error`;
- connect/read таймаут (`LLM_UPSTREAM_TIMEOUT_S`, 1..3600, по умолчанию 10 с) → `upstream_timeout`;
- сетевая ошибка/недоступность → `upstream_unavailable`;
- пустой/некорректный URL → `upstream_not_configured`;
- JSON не разобран, `content` или `usage.prompt_tokens`/`usage.completion_tokens` отсутствуют или отрицательны → `upstream_bad_response`;
- текст ответа upstream не логируется и в БД не сохраняется; клиенту при ошибке возвращается только нормализованный код и `request_id`.

## 4. CLI и переменные окружения

| Команда | Назначение | Результат |
| --- | --- | --- |
| `java -jar llm-proxy.jar serve` | Запуск HTTP-службы (режим по умолчанию) | Процесс слушает `LLM_PROXY_BIND_HOST:LLM_PROXY_PORT`, схема БД проверяется Liquibase |
| `java -jar llm-proxy.jar init-db [--db <path>]` | Создать/обновить схему БД | `Database schema initialized` |
| `java -jar llm-proxy.jar create-account --login <login> --role <developer\|analyst> [--db <path>]` | Создать учётную запись и выпустить токен | `account_id`, `login`, `role`, `token` (один раз), предупреждение о сохранении токена |
| `java -jar llm-proxy.jar --help` / `-h` / `help` | Справка | Текст команд и переменных |

Ошибки CLI: неизвестная команда — код выхода 2; ошибка валидации/занятый логин/ошибка БД — код выхода 1 и сообщение в stderr. `--db` задаёт путь файловой БД без `jdbc:`; иначе используется `LLM_PROXY_DB_PATH` или `./data/llm_proxy`.

**Переменные окружения:**

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `LLM_PROXY_BIND_HOST` | `127.0.0.1` | Адрес прослушивания |
| `LLM_PROXY_PORT` | `8080` | TCP-порт |
| `LLM_PROXY_DB_PATH` | `./data/llm_proxy` | Путь файла H2 без расширения `.mv.db` |
| `LLM_UPSTREAM_URL` | пусто | URL completion корпоративной LLM |
| `LLM_UPSTREAM_API_KEY` | пусто | Ключ upstream; секрет, не коммитить и не логировать |
| `LLM_UPSTREAM_TIMEOUT_S` | `10` | Таймаут connect/read в секундах (ограничивается 1..3600 в клиенте) |
| `LOGGING_FILE_NAME` | не задано (в стенде `/var/log/llm-proxy/llm-proxy.log`) | Файл журнала приложения |

Правила валидации CLI: `login` соответствует `^[A-Za-z0-9._-]{1,50}$`, роль только `developer` или `analyst`, логин уникален. Токен генерируется как 32 случайных байта в Base64 URL без padding; в БД пишется SHA-256 hex (64 символа).

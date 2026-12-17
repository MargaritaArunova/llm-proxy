# llm-proxy

Учебный курсовой проект: прокси-сервис для запросов к корпоративной LLM (llm-proxy) для последующего анализа профиля разработчика. Версия **1.0.0**.

Сервис принимает запросы разработчиков по Bearer-токену, проксирует их к корпоративной LLM, сохраняет только метаданные (модель, статус, токены, задержку, код ошибки) без промптов и ответов и отдаёт аналитику агрегированный профиль разработчика за период.

## Стек

- Kotlin 1.9.25, Spring Boot 3.3.5, Java 21, Gradle 8.10.2 (Kotlin DSL)
- Spring Web, Validation, Data JPA, Liquibase, H2 (файловая БД), Jackson (`snake_case`, строгая типизация)
- JUnit 5 / kotlin-test, MockMvc (26 автотестов)
- Офлайн-поставка: fat jar + вложенная Eclipse Temurin JRE 21.0.5+11 x64 + systemd + скрипты установки

## Структура

```
build.gradle.kts, settings.gradle.kts, gradlew*   сборка
src/main/kotlin/ru/llmproxy/                      код сервиса и CLI
src/main/resources/                               application.yml, Liquibase changelog
src/test/kotlin/ru/llmproxy/                      автотесты
deploy/                                           systemd unit, env-пример, install/uninstall
scripts/build-offline-bundle.sh                   сборка офлайн-комплекта
docs/                                             комплект документации 00–11 и индекс
```

## Сборка и тесты

На машине сборки с JDK 21:

```bash
./gradlew test bootJar
```

Fat jar: `build/libs/llm-proxy.jar`.

## Запуск и CLI

```bash
java -jar build/libs/llm-proxy.jar serve
java -jar build/libs/llm-proxy.jar init-db --db ./data/llm_proxy
java -jar build/libs/llm-proxy.jar create-account --login dev1 --role developer --db ./data/llm_proxy
java -jar build/libs/llm-proxy.jar --help
```

Переменные окружения: `LLM_PROXY_BIND_HOST` (127.0.0.1), `LLM_PROXY_PORT` (8080), `LLM_PROXY_DB_PATH` (./data/llm_proxy), `LLM_UPSTREAM_URL`, `LLM_UPSTREAM_API_KEY`, `LLM_UPSTREAM_TIMEOUT_S` (10), `LOGGING_FILE_NAME`. Ключ upstream не коммитить и не логировать; токены учётных записей показываются один раз, в БД хранится SHA-256.

## API и БД

- Контракт API, ошибки, формат upstream и CLI: [docs/03-API.md](docs/03-API.md)
- Схема БД, DDL, жизненный цикл статусов и примеры SQL: [docs/04-Схема-БД.md](docs/04-Схема-БД.md)

Основные эндпоинты: `GET /healthz`, `GET /api/v1/me`, `POST /api/v1/requests`, `GET /api/v1/requests?limit=20`, `GET /api/v1/profile/{developerId}?date_from=YYYY-MM-DD&date_to=YYYY-MM-DD`.

## Офлайн-развёртывание на Astra Linux SE

1. На машине сборки (нужен доступ к Maven Central и архиву Temurin JRE 21 x64 либо заранее заданный `JRE_ARCHIVE`):

```bash
scripts/build-offline-bundle.sh
```

Результат: `dist/llm-proxy-offline-1.0.0/` и `dist/llm-proxy-offline-1.0.0.tar.gz` с `llm-proxy.jar`, `jre/`, `deploy/`, `docs/`, `README.md` и `SHA256SUMS`.

2. На чистой ВМ Astra Linux SE без интернета:

```bash
tar -xzf llm-proxy-offline-1.0.0.tar.gz
cd llm-proxy-offline-1.0.0
sha256sum -c SHA256SUMS
sudo ./deploy/install.sh
```

Полная инструкция: [docs/09-Инструкция-развертывания.md](docs/09-Инструкция-развертывания.md). Установка создаёт системного пользователя `llmproxy`, каталоги `/opt/llm-proxy`, `/var/lib/llm-proxy`, `/var/log/llm-proxy`, `/etc/llm-proxy`, службу systemd с ограничениями и слушает `127.0.0.1:8080`. Токены выпускаются CLI `create-account` **при остановленной службе**. Режим защищённости ОС не понижать.

## Документация

Полный комплект по ГОСТ 34.602-2020 / ГОСТ Р 56939-2024 и индекс: [docs/README.md](docs/README.md). Ключевые документы: заявка (`00`), пояснительная записка (`01`), ТЗ (`02`), план разработки (`05`), план тестирования и модель угроз (`06`), трассировка (`07`), паспорт стенда (`08`), инструкция развёртывания (`09`), перечень элементов конфигурации и секреты (`10`), журнал прогона (`11`).

## Известные ограничения версии 1.0.0

Нет rate limit и квот; нет TLS-терминатора/reverse proxy (только loopback); файловая H2 — один процесс-писатель; аварийный `pending` после обрыва не восстанавливается автоматически; свои токены без SSO и штатного отзыва; статический анализ/фаззинг не выполнялись; ротация журналов не настроена; стендовый прогон на Astra Linux SE заполняется в `docs/11-Журнал-прогона.md` после фактического выполнения.

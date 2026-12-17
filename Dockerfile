FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /build

# кэшируем зависимости отдельным слоем до копирования исходников
COPY gradle/         gradle/
COPY gradlew         gradlew
COPY build.gradle.kts settings.gradle.kts ./

RUN chmod +x gradlew && ./gradlew --no-daemon dependencies --configuration compileClasspath --configuration runtimeClasspath -q || true

COPY src/ src/
RUN ./gradlew --no-daemon test bootJar cyclonedxBom -q

FROM eclipse-temurin:21-jre-alpine

# непривилегированный пользователь службы
RUN addgroup -S llmproxy && adduser -S -G llmproxy llmproxy

WORKDIR /app

COPY --from=builder --chown=llmproxy:llmproxy /build/build/libs/llm-proxy.jar ./llm-proxy.jar
COPY --from=builder --chown=llmproxy:llmproxy /build/build/reports/bom.json      ./bom.json

RUN mkdir -p /data /logs \
 && chown llmproxy:llmproxy /data /logs

USER llmproxy

ENV LLM_PROXY_BIND_HOST=0.0.0.0 \
    LLM_PROXY_PORT=8080 \
    LLM_PROXY_DB_PATH=/data/llm_proxy \
    LLM_UPSTREAM_URL="" \
    LLM_UPSTREAM_API_KEY="" \
    LLM_UPSTREAM_TIMEOUT_S=10

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=3s --start-period=10s --retries=3 \
    CMD wget -qO- http://localhost:8080/healthz || exit 1

ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/llm-proxy.jar", "serve"]

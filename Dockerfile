# Imagem do atelie-core. Build: docker build -t atelie-core .
# Observabilidade: variaveis OTEL_* (traces/logs via OTLP) e PYROSCOPE_* (profiling continuo) no runtime;
# ver docs/observability-agent-spec.md e compose.observability.yaml.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests -Djacoco.skip=true \
    && cp target/atelie-digital-*.jar target/app.jar

FROM eclipse-temurin:21-jre
ARG PYROSCOPE_VERSION=2.9.2
WORKDIR /app
RUN groupadd --system atelie && useradd --system --gid atelie atelie \
    && install -d -m 755 /opt/agents
# Agente Java do Grafana Pyroscope: so e carregado quando PYROSCOPE_ENABLED=true
ADD --chmod=444 https://github.com/grafana/pyroscope-java/releases/download/v${PYROSCOPE_VERSION}/pyroscope.jar /opt/agents/pyroscope.jar
COPY --from=build /workspace/target/app.jar /app/app.jar
USER atelie

# 8080 = API publica (via proxy); 8081 = Actuator/Prometheus, somente na rede interna (nunca publicar)
EXPOSE 8080 8081
ENV PYROSCOPE_ENABLED=false \
    LOGGING_CONFIG=classpath:logback-structured.xml \
    LOGGING_STRUCTURED_FORMAT_CONSOLE=br.com.ateliedigital.observability.AtelieJsonLogFormatter
ENTRYPOINT ["sh", "-c", "if [ \"$PYROSCOPE_ENABLED\" = \"true\" ]; then AGENT='-javaagent:/opt/agents/pyroscope.jar'; fi; exec java $AGENT $JAVA_OPTS -jar /app/app.jar"]

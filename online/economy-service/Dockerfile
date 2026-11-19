# syntax=docker/dockerfile:1
# Contexto de build: a RAIZ do repositorio (precisa do :core-engine e do :ai, usados so leitura)
#   docker build -f online/economy-service/Dockerfile -t gtranca/economy-service:dev .
# O .dockerignore ao lado (economy-service/Dockerfile.dockerignore) limita o contexto ao necessario.
# Cache mount em /root/.gradle (BuildKit): guarda dependencias e o build cache local do Gradle
# entre builds (precisa de BuildKit ativo; no Docker Desktop recente e o padrao).
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY core-engine ./core-engine
COPY ai ./ai
COPY online ./online
WORKDIR /src/online
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew
# sharing=locked: evita que os 4 servicos baixem/descomprimam o mesmo gradle-9.8.0-bin.zip em paralelo
# (o wrapper do Gradle tem um lock interno de 120s; com acesso simultaneo ao cache, quem perde a corrida estoura o timeout).
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon :economy-service:installDist -x test

FROM eclipse-temurin:17-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --no-create-home gtranca
COPY --from=build /src/online/economy-service/build/install/economy-service /opt/economy-service
USER 10001
ENV PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 \
  CMD curl -fsS http://localhost:${PORT}/health || exit 1
ENTRYPOINT ["/opt/economy-service/bin/economy-service"]

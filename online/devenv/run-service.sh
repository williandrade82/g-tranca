#!/usr/bin/env bash
# Ambiente de desenvolvimento (docker-compose.devenv.yml): compila e roda os servicos Kotlin direto do
# codigo montado em /src, sem build de imagem, num container so (um daemon Gradle so: o cache do Gradle
# nao pode ser dividido entre containers, o lock entre processos nao atravessa containers).
#
# Variaveis: SERVICES (todos que sobem), RELOAD_SERVICES (os com hot reload), POLL_SECONDS.
#
# Hot reload por POLLING: o Docker Desktop no Windows/WSL2 nao propaga eventos inotify de edicoes no NTFS
# para bind mounts, entao "gradle -t" e o auto-reload do Ktor nao percebem nada. A cada POLL_SECONDS procura
# arquivo mais novo que a ultima compilacao; achando, recompila (installDist, daemon quente) e, se compilou,
# reinicia so aquele processo. Erro de compilacao: a versao anterior continua no ar.
set -u
SERVICES="${SERVICES:-lobby-service game-service economy-service admin-api}"
RELOAD_SERVICES="${RELOAD_SERVICES:-lobby-service}"
POLL_SECONDS="${POLL_SECONDS:-1}"
cd /src/online
declare -A PIDS STAMPS

# Porta e diferencas de configuracao por servico (no docker-compose.yml cada um tem o seu container; aqui
# dividem um, entao cada processo ganha a propria porta e os valores que divergem).
service_env() {
  case "$1" in
    lobby-service)   echo "PORT=8081 TRUST_FORWARDED_FOR=true RATE_LIMIT_PER_MINUTE=120 JAVA_OPTS=-Xmx384m" ;;
    game-service)    echo "PORT=8082 TRUST_FORWARDED_FOR=true JAVA_OPTS=-Xmx384m" ;;
    economy-service) echo "PORT=8083 JAVA_OPTS=-Xmx256m" ;;
    admin-api)       echo "PORT=8084 TRUST_FORWARDED_FOR=false RATE_LIMIT_PER_MINUTE=60 JAVA_OPTS=-Xmx256m" ;;
  esac
}

watch_paths() {
  echo "$1/src/main $1/build.gradle.kts contracts/src/main /src/core-engine/src/main /src/ai/src/main gradle/libs.versions.toml"
}

build() {
  local tasks=() t0=$(date +%s)
  for s in "$@"; do tasks+=(":$s:installDist"); done
  echo "[devenv] compilando $*..."
  if bash ./gradlew --console=plain -q "${tasks[@]}" -x test; then
    echo "[devenv] compilado em $(( $(date +%s) - t0 ))s: $*"
    return 0
  fi
  echo "[devenv] ERRO de compilacao ($*); mantendo a versao anterior no ar"
  return 1
}

start() {
  # shellcheck disable=SC2046
  # Sem pipe: $! e o proprio processo (o script do installDist faz exec do java). O prefixo vai por
  # substituicao de processo.
  env $(service_env "$1") "/src/online/$1/build/install/$1/bin/$1" > >(sed -u "s/^/[$1] /") 2>&1 &
  PIDS[$1]=$!
  echo "[devenv] $1 no ar"
}

stop() {
  local pid="${PIDS[$1]:-}"
  [ -n "$pid" ] || return 0
  kill -TERM "$pid" 2>/dev/null
  wait "$pid" 2>/dev/null
  PIDS[$1]=""
}
trap 'for s in $SERVICES; do stop "$s"; done; exit 0' TERM INT

for s in $RELOAD_SERVICES; do STAMPS[$s]="/tmp/devenv-stamp-$s"; touch "${STAMPS[$s]}"; done
# shellcheck disable=SC2086
until build $SERVICES; do sleep 10; done
for s in $SERVICES; do start "$s"; done

while true; do
  sleep "$POLL_SECONDS"
  for s in $RELOAD_SERVICES; do
    # shellcheck disable=SC2046
    changed=$(find $(watch_paths "$s") -type f -newer "${STAMPS[$s]}" -print -quit 2>/dev/null)
    [ -z "$changed" ] && continue
    echo "[devenv] mudanca detectada: $changed"
    touch "${STAMPS[$s]}"
    if build "$s"; then stop "$s"; start "$s"; fi
  done
done

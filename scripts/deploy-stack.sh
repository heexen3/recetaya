#!/usr/bin/env bash
# ------------------------------------------------------------------
# Despliega (o actualiza) el stack RecetaYa en Docker Swarm. Ejecutar en un MANAGER.
# Uso:  ./scripts/deploy-stack.sh [archivo.env]      (por defecto .env)
#  1. Carga variables (DOCKERHUB_USER, TAG, DB_USER, DB_PASSWORD, JWT_SECRET, ...)
#  2. Crea los Docker Secrets si no existen
#  3. docker stack deploy --with-registry-auth
# ------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")/.."

ENV_FILE="${1:-.env}"
STACK="${STACK_NAME:-recetaya}"

if [[ -f "$ENV_FILE" ]]; then
  # shellcheck disable=SC1090
  set -a; source "$ENV_FILE"; set +a
fi
: "${DOCKERHUB_USER:?Falta DOCKERHUB_USER}"
: "${DB_USER:?Falta DB_USER}"
: "${DB_PASSWORD:?Falta DB_PASSWORD}"
: "${JWT_SECRET:?Falta JWT_SECRET}"
export TAG="${TAG:-latest}"

crear_secret() {
  local nombre="$1" valor="$2"
  if docker secret inspect "$nombre" >/dev/null 2>&1; then
    echo ">> secret $nombre ya existe (los secrets son inmutables; para rotarlo: docker secret rm $nombre)"
  else
    printf '%s' "$valor" | docker secret create "$nombre" - >/dev/null
    echo ">> secret $nombre creado"
  fi
}
crear_secret recetaya_db_user     "$DB_USER"
crear_secret recetaya_db_password "$DB_PASSWORD"
crear_secret recetaya_jwt_secret  "$JWT_SECRET"

echo ">> Desplegando stack '$STACK' con imagenes ${DOCKERHUB_USER}/recetaya-*:${TAG}"
docker stack deploy -c docker-stack.yml --with-registry-auth --prune "$STACK"

echo
docker stack services "$STACK"
echo
echo "Seguimiento:  docker stack ps $STACK   |   docker service logs -f ${STACK}_api-gateway"

#!/usr/bin/env bash
# ------------------------------------------------------------------
# Escala un servicio del stack hacia arriba o hacia abajo (IE8).
# Uso:  ./scripts/scale.sh <servicio> <replicas>
#   ej: ./scripts/scale.sh ms-recetas 4      (escala hacia arriba)
#       ./scripts/scale.sh ms-recetas 1      (escala hacia abajo)
# ------------------------------------------------------------------
set -euo pipefail
STACK="${STACK_NAME:-recetaya}"

if [[ $# -ne 2 ]]; then
  echo "Uso: $0 <servicio> <replicas>"
  echo "Servicios:"; docker stack services "$STACK" --format '  {{.Name}}  ({{.Replicas}})'
  exit 1
fi
SERVICIO="$1"; REPLICAS="$2"
[[ "$SERVICIO" == "$STACK"_* ]] || SERVICIO="${STACK}_${SERVICIO}"

case "$SERVICIO" in
  *_db-*) echo "Las BDs no se escalan (volumen local, 1 replica)."; exit 1 ;;
esac

echo ">> Antes:";  docker service ls --filter "name=$SERVICIO"
docker service scale "$SERVICIO=$REPLICAS"
echo ">> Despues:"; docker service ls --filter "name=$SERVICIO"
echo ">> Distribucion por nodo:"
docker service ps "$SERVICIO" --filter desired-state=running --format '  {{.Name}}  ->  {{.Node}}  ({{.CurrentState}})'

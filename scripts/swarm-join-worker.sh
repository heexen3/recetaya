#!/usr/bin/env bash
# ------------------------------------------------------------------
# Une el nodo actual al Swarm como WORKER (o MANAGER) (IE7).
# Uso:  ./scripts/swarm-join-worker.sh <IP_MANAGER> <TOKEN> [IP_ANUNCIADA]
#   El TOKEN se obtiene en el manager con:  docker swarm join-token -q worker
#   (para sumar un manager use el token de:  docker swarm join-token -q manager)
# ------------------------------------------------------------------
set -euo pipefail

if [[ $# -lt 2 ]]; then
  echo "Uso: $0 <IP_MANAGER> <TOKEN> [IP_ANUNCIADA]" >&2
  exit 1
fi
MANAGER_IP="$1"
JOIN_TOKEN="$2"
ADVERTISE_ADDR="${3:-}"

if docker info --format '{{.Swarm.LocalNodeState}}' | grep -q active; then
  echo ">> Este nodo ya pertenece a un Swarm. Para salir: docker swarm leave"
  exit 0
fi

ARGS=(--token "$JOIN_TOKEN")
[[ -n "$ADVERTISE_ADDR" ]] && ARGS+=(--advertise-addr "$ADVERTISE_ADDR")
docker swarm join "${ARGS[@]}" "${MANAGER_IP}:2377"

echo ">> Nodo unido. Verifica en el manager con:  docker node ls"

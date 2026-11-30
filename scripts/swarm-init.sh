#!/usr/bin/env bash
# ------------------------------------------------------------------
# Inicializa el nodo actual como MANAGER de Docker Swarm (IE7).
# Uso:  ./scripts/swarm-init.sh [IP_ANUNCIADA]
#   IP_ANUNCIADA: IP privada del manager (en EC2, la IP privada de la VPC).
#                 Si se omite, se intenta detectar automaticamente.
# Al terminar imprime los comandos 'docker swarm join' para workers y managers.
# ------------------------------------------------------------------
set -euo pipefail

ADVERTISE_ADDR="${1:-}"
if [[ -z "$ADVERTISE_ADDR" ]]; then
  # EC2: metadata IMDSv2; si no, primera IP de la maquina
  TOKEN=$(curl -s -m 2 -X PUT "http://169.254.169.254/latest/api/token" \
          -H "X-aws-ec2-metadata-token-ttl-seconds: 60" 2>/dev/null || true)
  if [[ -n "$TOKEN" ]]; then
    ADVERTISE_ADDR=$(curl -s -m 2 -H "X-aws-ec2-metadata-token: $TOKEN" \
          http://169.254.169.254/latest/meta-data/local-ipv4 || true)
  fi
  ADVERTISE_ADDR="${ADVERTISE_ADDR:-$(hostname -I | awk '{print $1}')}"
fi

if docker info --format '{{.Swarm.LocalNodeState}}' | grep -q active; then
  echo ">> Este nodo ya pertenece a un Swarm."
else
  echo ">> Inicializando Swarm con --advertise-addr $ADVERTISE_ADDR"
  docker swarm init --advertise-addr "$ADVERTISE_ADDR"
fi

# Etiqueta util para ubicar servicios con estado (BDs) en este nodo
docker node update --label-add role=db "$(docker info --format '{{.Swarm.NodeID}}')" >/dev/null

echo
echo "================  Unir WORKERS  ================"
docker swarm join-token worker | grep "docker swarm join"
echo
echo "================  Unir MANAGERS adicionales (usar numero impar: 3, 5...) ================"
docker swarm join-token manager | grep "docker swarm join"
echo
echo "Puertos que deben estar abiertos entre nodos: 2377/tcp, 7946/tcp+udp, 4789/udp (y ESP/IP 50 si la red overlay es cifrada)."
echo "Siguiente paso: ./scripts/deploy-stack.sh"

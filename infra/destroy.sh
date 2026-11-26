#!/usr/bin/env bash
# Elimina el stack CloudFormation de RecetaYa (EC2, SQS, Lambda, API Gateway) para no consumir credito del Learner Lab.
# El bucket de artefactos se conserva (borrarlo con: aws s3 rb s3://<bucket> --force).
set -euo pipefail
export AWS_DEFAULT_REGION="${AWS_REGION:-us-east-1}"
STACK_NAME="${STACK_NAME:-recetaya}"
read -r -p "Eliminar el stack '$STACK_NAME'? (s/N) " r
[[ "$r" == "s" || "$r" == "S" ]] || exit 0
aws cloudformation delete-stack --stack-name "$STACK_NAME"
aws cloudformation wait stack-delete-complete --stack-name "$STACK_NAME"
aws ssm delete-parameter --name "/${PROJECT:-recetaya}/swarm/worker-token" 2>/dev/null || true
echo "Stack eliminado."

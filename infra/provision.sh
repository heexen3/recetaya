#!/usr/bin/env bash
# ------------------------------------------------------------------
# Provisiona/actualiza la infraestructura de RecetaYa en AWS (IE5) con AWS CLI + CloudFormation.
# Pensado para AWS Academy Learner Lab (usa LabRole / LabInstanceProfile / vockey; no crea roles IAM).
#
# Requisitos: aws CLI v2 con credenciales activas (en Learner Lab: AWS Details -> AWS CLI, incluye
#             AWS_SESSION_TOKEN y caduca ~4 h), Maven y JDK 21 (para compilar la Lambda).
#
# Uso:
#   export LAMBDA_SERVICE_PASSWORD='...'  ORIGIN_VERIFY_SECRET='...'
#   ./infra/provision.sh
#
# Variables opcionales: AWS_REGION (us-east-1), PROJECT (recetaya), STACK_NAME (recetaya),
#   LAB_ROLE_ARN (arn:aws:iam::<cuenta>:role/LabRole), KEY_NAME (vockey), INSTANCE_TYPE (t3.medium),
#   SSH_CIDR (0.0.0.0/0), VERSION (git sha), SKIP_LAMBDA_BUILD=1 (usa el jar ya compilado)
# Salidas: infra/outputs.env (y $GITHUB_OUTPUT si corre en GitHub Actions)
# ------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")/.."

export AWS_REGION="${AWS_REGION:-us-east-1}"
export AWS_DEFAULT_REGION="$AWS_REGION"
PROJECT="${PROJECT:-recetaya}"
STACK_NAME="${STACK_NAME:-$PROJECT}"
KEY_NAME="${KEY_NAME:-vockey}"
INSTANCE_TYPE="${INSTANCE_TYPE:-t3.medium}"
SSH_CIDR="${SSH_CIDR:-0.0.0.0/0}"
: "${LAMBDA_SERVICE_PASSWORD:?Define LAMBDA_SERVICE_PASSWORD (password del usuario svc.lambda)}"
: "${ORIGIN_VERIFY_SECRET:?Define ORIGIN_VERIFY_SECRET (secreto API Gateway -> gateway Spring)}"
VERSION="${VERSION:-$(git rev-parse --short HEAD 2>/dev/null || date +%Y%m%d%H%M%S)}"

echo ">> Verificando credenciales AWS..."
ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
LAB_ROLE_ARN="${LAB_ROLE_ARN:-arn:aws:iam::${ACCOUNT_ID}:role/LabRole}"
BUCKET="${ARTIFACT_BUCKET:-${PROJECT}-artifacts-${ACCOUNT_ID}-${AWS_REGION}}"
echo "   cuenta=$ACCOUNT_ID region=$AWS_REGION rol=$LAB_ROLE_ARN"

echo ">> [1/4] Bucket de artefactos s3://$BUCKET"
if ! aws s3api head-bucket --bucket "$BUCKET" 2>/dev/null; then
  if [[ "$AWS_REGION" == "us-east-1" ]]; then
    aws s3api create-bucket --bucket "$BUCKET" >/dev/null
  else
    aws s3api create-bucket --bucket "$BUCKET" \
        --create-bucket-configuration LocationConstraint="$AWS_REGION" >/dev/null
  fi
  aws s3api put-public-access-block --bucket "$BUCKET" --public-access-block-configuration \
      BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
  echo "   creado"
fi

echo ">> [2/4] Compilando y subiendo la Lambda (version $VERSION)"
JAR=lambda-reserva-stock/target/lambda-reserva-stock.jar
if [[ "${SKIP_LAMBDA_BUILD:-0}" != "1" || ! -f "$JAR" ]]; then
  (cd lambda-reserva-stock && mvn -B -q package -DskipTests)
fi
S3_KEY="lambda/lambda-reserva-stock-${VERSION}.jar"
aws s3 cp "$JAR" "s3://$BUCKET/$S3_KEY" --only-show-errors

echo ">> [3/4] Desplegando stack CloudFormation '$STACK_NAME' (SQS, DLQ, Lambda, API Gateway, EC2 Swarm)"
aws cloudformation deploy \
  --stack-name "$STACK_NAME" \
  --template-file infra/cloudformation.yml \
  --no-fail-on-empty-changeset \
  --tags Project="$PROJECT" \
  --parameter-overrides \
      ProjectName="$PROJECT" \
      LabRoleArn="$LAB_ROLE_ARN" \
      KeyName="$KEY_NAME" \
      InstanceType="$INSTANCE_TYPE" \
      SshCidr="$SSH_CIDR" \
      ArtifactBucket="$BUCKET" \
      LambdaS3Key="$S3_KEY" \
      LambdaServicePassword="$LAMBDA_SERVICE_PASSWORD" \
      OriginVerifySecret="$ORIGIN_VERIFY_SECRET"

echo ">> [4/4] Salidas"
salida() {
  aws cloudformation describe-stacks --stack-name "$STACK_NAME" \
      --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}
API_ENDPOINT=$(salida ApiEndpoint)
QUEUE_URL=$(salida QueueUrl)
DLQ_URL=$(salida DeadLetterQueueUrl)
MANAGER_IP=$(salida ManagerPublicIp)
LAMBDA_NAME=$(salida LambdaFunctionName)

cat > infra/outputs.env <<OUT
API_ENDPOINT=$API_ENDPOINT
SQS_QUEUE_URL=$QUEUE_URL
DLQ_URL=$DLQ_URL
EC2_HOST=$MANAGER_IP
LAMBDA_NAME=$LAMBDA_NAME
ARTIFACT_BUCKET=$BUCKET
LAMBDA_S3_KEY=$S3_KEY
OUT
cat infra/outputs.env

if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  {
    echo "api_endpoint=$API_ENDPOINT"
    echo "queue_url=$QUEUE_URL"
    echo "manager_ip=$MANAGER_IP"
    echo "lambda_name=$LAMBDA_NAME"
    echo "artifact_bucket=$BUCKET"
    echo "lambda_s3_key=$S3_KEY"
  } >> "$GITHUB_OUTPUT"
fi
echo ">> Listo. Siguiente: desplegar el stack Swarm en $MANAGER_IP (./scripts/deploy-stack.sh) o dejar que lo haga el pipeline."

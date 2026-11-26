# Infraestructura AWS (IaC): AWS Academy Learner Lab

`cloudformation.yml` crea todo lo que el sistema usa en la nube. **No crea roles IAM**: Learner Lab no lo permite, así que se usan los existentes `LabRole` (Lambda) y `LabInstanceProfile` (EC2).

| Recurso | Nombre | Propósito |
|---|---|---|
| SQS | `recetaya-receta-emitida` | Cola de los eventos `RECETA_EMITIDA` y `RECETA_ANULADA` (productor: `ms-recetas`, consumidor: la Lambda) |
| SQS (DLQ) | `recetaya-receta-emitida-dlq` | Mensajes que fallaron 3 veces (monitoreo) |
| Lambda | `recetaya-reserva-stock` | Consumidor serverless: reserva stock en `ms-inventario` |
| Event source mapping | SQS → Lambda | Lotes de 5 con `ReportBatchItemFailures` |
| API Gateway (HTTP API) | `recetaya-api` | Entrada pública HTTPS; throttling, CORS y logs de acceso; agrega `X-Origin-Verify` |
| EC2 ×2 + EIP | `recetaya-swarm-manager`, `recetaya-swarm-worker-1` | Clúster Docker Swarm (Amazon Linux 2023 + Docker) |
| Security group | `recetaya-swarm-sg` | SSH, 8080 y puertos internos de Swarm (2377, 7946, 4789, ESP) |

El manager ejecuta `docker swarm init` en el *user data* y publica el token de unión en SSM Parameter Store (`/recetaya/swarm/worker-token`). El worker lo lee y se une solo. Si `LabRole` no tuviera permiso SSM, une el worker a mano con `scripts/swarm-join-worker.sh` (ver README principal).

## Uso

```bash
# Credenciales del Learner Lab (AWS Details -> AWS CLI): pegarlas en ~/.aws/credentials o exportarlas
export AWS_REGION=us-east-1
export LAMBDA_SERVICE_PASSWORD='una-clave-larga'
export ORIGIN_VERIFY_SECRET="$(openssl rand -hex 24)"

./infra/provision.sh      # bucket S3 + jar de la Lambda + aws cloudformation deploy
cat infra/outputs.env     # API_ENDPOINT, SQS_QUEUE_URL, EC2_HOST, ...
./infra/destroy.sh        # al terminar la sesión, para no gastar crédito
```

En el pipeline (`.github/workflows/ci-cd.yml`), el job `provision` ejecuta este mismo script.

> **Learner Lab**: las credenciales (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`) vencen cuando termina la sesión (~4 h). Al iniciar una sesión nueva hay que copiarlas otra vez, en local y en los *secrets* de GitHub. Al detener el lab las EC2 se apagan; al volver a encenderlas, la IP elástica del manager se mantiene.

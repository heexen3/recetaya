# lambda-reserva-stock: función serverless (AWS Lambda, Java 21)

Consumidor de la cola **Amazon SQS** `recetaya-receta-emitida`. Implementa la **reserva asíncrona de stock** del diagrama de arquitectura:

```
Médico ──► API Gateway ──► ms-recetas ──(evento RECETA_EMITIDA)──► SQS ──► Lambda ──► API Gateway ──► ms-inventario
                                                                     │
                                                                     └──(3 intentos fallidos)──► DLQ recetaya-receta-emitida-dlq
```

- **Disparador**: event source mapping SQS → Lambda (lotes de hasta 5 mensajes).
- **Lógica**: por cada medicamento de la receta llama a `PUT /api/stock/reservar` de `ms-inventario`. Entra por el API Gateway con el JWT de un usuario de servicio.
- **Errores**: usa *partial batch response* (`ReportBatchItemFailures`), así que solo vuelven a la cola los mensajes que fallaron. Después de `maxReceiveCount = 3` intentos, SQS los mueve a la **DLQ**, que es el punto de monitoreo.
- **Sucursal**: se usa `sucursalId` del evento y, si no viene, la variable `SUCURSAL_ID_DEFAULT`.

| Variable de entorno | Ejemplo | Descripción |
|---|---|---|
| `API_BASE_URL` | `https://abc123.execute-api.us-east-1.amazonaws.com` | URL de AWS API Gateway (o `http://<ip>:8080`) |
| `LAMBDA_USER` / `LAMBDA_PASSWORD` | `svc.lambda` / `****` | Usuario de servicio registrado en `ms-auth` |
| `SUCURSAL_ID_DEFAULT` | `1` | Sucursal si el evento no trae una |

Handler: `cl.recetaya.lambda.ReservaStockHandler::handleRequest` · Runtime: `java21` · Rol: `LabRole` (AWS Academy).

## Compilar y probar

```bash
cd lambda-reserva-stock
mvn verify                                 # tests unitarios + target/lambda-reserva-stock.jar (fat jar)
```

Los tests usan `events/sqs-receta-emitida.json`, el mismo evento que se usa para invocarla en AWS.

## Desplegar

La función se crea con `infra/cloudformation.yml` (SQS + DLQ + Lambda + trigger) mediante `infra/provision.sh` o el pipeline de GitHub Actions. Para actualizar solo el código:

```bash
aws lambda update-function-code --function-name recetaya-reserva-stock \
    --zip-file fileb://target/lambda-reserva-stock.jar
aws lambda wait function-updated --function-name recetaya-reserva-stock
```

Antes de la primera ejecución, registra el usuario de servicio (el pipeline lo hace en el smoke test):

```bash
curl -X POST "$API/api/auth/registro" -H 'Content-Type: application/json' \
     -d '{"username":"svc.lambda","password":"<LAMBDA_PASSWORD>","nombreCompleto":"Servicio Lambda","rol":"FARMACEUTICO"}'
```

## Probar en AWS

```bash
# 1) Invocación directa con el evento de prueba
aws lambda invoke --function-name recetaya-reserva-stock \
    --cli-binary-format raw-in-base64-out \
    --payload file://events/sqs-receta-emitida.json salida.json && cat salida.json
#    -> {"batchItemFailures":[]}

# 2) Extremo a extremo por la cola (productor manual)
QUEUE_URL=$(aws cloudformation describe-stacks --stack-name recetaya \
    --query "Stacks[0].Outputs[?OutputKey=='QueueUrl'].OutputValue" --output text)
aws sqs send-message --queue-url "$QUEUE_URL" --message-body file://events/mensaje-receta-emitida.json

# 3) Ver los logs de la función
aws logs tail /aws/lambda/recetaya-reserva-stock --follow

# 4) Mensajes que terminaron en la DLQ
DLQ_URL=$(aws cloudformation describe-stacks --stack-name recetaya \
    --query "Stacks[0].Outputs[?OutputKey=='DeadLetterQueueUrl'].OutputValue" --output text)
aws sqs get-queue-attributes --queue-url "$DLQ_URL" --attribute-names ApproximateNumberOfMessages
```

En el flujo real, el productor es `ms-recetas` con `EVENTOS_PUBLICADOR=sqs` y `SQS_QUEUE_URL`. Al emitir una receta (`POST /api/recetas`) el evento llega a la cola y la Lambda reserva el stock. Para comprobarlo, consulta `GET /api/stock/consulta?medicamentoId=1&sucursalId=1` antes y después.

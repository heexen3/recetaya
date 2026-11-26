# lambda-reserva-stock: función serverless (AWS Lambda, Java 21)

Consumidor de la cola **Amazon SQS** `recetaya-receta-emitida`. Implementa la **reserva asíncrona de stock** del diagrama de arquitectura:

```
Médico ──► API Gateway ──► ms-recetas ──(RECETA_EMITIDA / RECETA_ANULADA)──► SQS ──► Lambda ──► API Gateway ──► ms-inventario
                                                                               │
                                                                               └──(3 intentos fallidos)──► DLQ
```

| Evento | Acción en ms-inventario | Resultado |
|---|---|---|
| `RECETA_EMITIDA` | `POST /api/reservas` | Descuenta el stock y deja la reserva **RESERVADA** |
| `RECETA_ANULADA` | `POST /api/reservas/receta/{id}/liberar` | Devuelve el stock y deja la reserva **LIBERADA** |

**Regla de negocio: el stock se descuenta una sola vez.** Lo descuenta la Lambda al emitir la receta. Al dispensar, `ms-dispensacion` llama a `POST /api/reservas/receta/{id}/consumir`, que pasa la reserva a **CONSUMIDA** sin volver a descontar:
- Si lo entregado difiere de lo reservado, solo se ajusta la diferencia.
- Si se dispensa en otra sucursal, se devuelve el stock reservado y se descuenta en la sucursal que entrega.
- Si todavía no hay reserva (la Lambda no alcanzó a procesar el evento, o no hay cola), se descuenta en ese momento y la reserva queda CONSUMIDA. El `RECETA_EMITIDA` que llegue después no hace nada.
- Si la receta se anula antes de que llegue la reserva, queda LIBERADA y un `RECETA_EMITIDA` tardío tampoco reserva.
- Una receta ya dispensada no se puede liberar (409).

Las operaciones son **idempotentes por receta** y transaccionales (todo o nada), así que los reintentos de SQS no descuentan dos veces.

- **Disparador**: event source mapping SQS → Lambda (lotes de hasta 5 mensajes).
- **Errores**: usa *partial batch response* (`ReportBatchItemFailures`), así que solo vuelven a la cola los mensajes que fallaron (por ejemplo, 409 por stock insuficiente). Después de `maxReceiveCount = 3` intentos van a la **DLQ**, que es el punto de monitoreo.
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

Los tests usan `events/sqs-receta-emitida.json` y `events/sqs-receta-anulada.json`, los mismos eventos que se usan para invocarla en AWS.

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

#    Anulación (libera la reserva de la receta 1)
aws sqs send-message --queue-url "$QUEUE_URL" --message-body file://events/mensaje-receta-anulada.json

# 3) Ver los logs de la función
aws logs tail /aws/lambda/recetaya-reserva-stock --follow

# 4) Mensajes que terminaron en la DLQ
DLQ_URL=$(aws cloudformation describe-stacks --stack-name recetaya \
    --query "Stacks[0].Outputs[?OutputKey=='DeadLetterQueueUrl'].OutputValue" --output text)
aws sqs get-queue-attributes --queue-url "$DLQ_URL" --attribute-names ApproximateNumberOfMessages
```

En el flujo real, el productor es `ms-recetas` con `EVENTOS_PUBLICADOR=sqs` y `SQS_QUEUE_URL`. Para comprobarlo:
1. Consulta `GET /api/stock/consulta?medicamentoId=1&sucursalId=1` (por ejemplo, 50).
2. Emite una receta (`POST /api/recetas`, 5 unidades). El stock baja a 45 y `GET /api/reservas/receta/{id}` muestra `RESERVADA`.
3. Dispensa (`POST /api/dispensaciones`). El stock **sigue en 45**, la respuesta trae `operacionStock: RESERVA_CONSUMIDA` y la reserva queda `CONSUMIDA`.
4. Si en vez de dispensar anulas la receta (`PATCH /api/recetas/{id}/anular`), la reserva pasa a `LIBERADA` y el stock vuelve a 50.

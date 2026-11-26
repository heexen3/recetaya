# Guion del video EP3: RecetaYa (3 a 8 minutos)

Hilo conductor: **"de un contenedor local a un sistema distribuido en AWS"**. Se narra con voz de ambos integrantes, con audífonos con micrófono, en un lugar sin ruido (IE16, IE17). Los tiempos son orientativos y suman ~7:45.

## Antes de grabar (no sale en el video)

1. Learner Lab: **Start Lab** y copiar las credenciales nuevas en los secrets de GitHub. Vencen en ~4 h.
2. Ejecutar el pipeline una vez (*Actions → Run workflow*) para que la infraestructura exista. Anotar:
   ```bash
   aws cloudformation describe-stacks --stack-name recetaya --query "Stacks[0].Outputs" --output table
   ```
   `API_ENDPOINT`, `QueueUrl`, `ManagerPublicIp`.
3. En Postman, crear el *environment* "AWS" con `baseUrl = <API_ENDPOINT>`.
4. Dejar abiertas cuatro pestañas:
   - una terminal local en `recetaya/`;
   - una terminal SSH al manager: `ssh -i labsuser.pem ec2-user@<ManagerPublicIp>`, luego `cd ~/recetaya`;
   - la consola AWS (SQS, Lambda, API Gateway, CloudWatch);
   - GitHub Actions.
5. Local: `cp .env.example .env` y `docker compose down -v`, para partir limpio.

---

## 0. Introducción (0:00 a 0:20)

> "Somos [nombres]. Presentamos RecetaYa: 4 microservicios Spring Boot y un gateway con JWT, cada uno con su PostgreSQL. En esta etapa lo llevamos a contenedores optimizados, Docker Swarm, CI/CD con GitHub Actions y AWS con SQS, Lambda y API Gateway."

Mostrar el diagrama de arquitectura (PDF) unos segundos.

## 1. IE2: contenedores locales y endpoints (0:20 a 1:10)

```bash
cat ms-recetas/Dockerfile          # multi-stage, jre-alpine, usuario no-root, HEALTHCHECK, capas
docker compose up -d --build --wait
docker compose ps                  # 9 contenedores (healthy); solo api-gateway publica :8080
docker images | grep recetaya
```

Postman (environment local, `baseUrl = http://localhost:8080`): **Run collection**. Mostrar `1.3 Login` (token), `3.1 Emitir receta` (201), `4.1 Dispensar` (201), `5.1` (401) y `5.4` (403, el médico no puede dispensar).

> "Cada imagen se compila en una etapa Maven con caché y corre sobre un JRE Alpine sin root, con healthcheck. Las BDs ya no se exponen: todo entra por el gateway."

## 2. IE3: docker-compose y despliegue en Swarm (1:10 a 2:00)

Mostrar `docker-compose.yml` (red interna, `depends_on: service_healthy`, variables desde `.env`) y luego `docker-stack.yml` (`deploy:`, `replicas`, `update_config`, `placement`, `secrets`, red overlay).

En la terminal SSH del manager:

```bash
docker node ls                     # manager + worker (Ready)
./scripts/deploy-stack.sh          # crea los Docker Secrets y hace docker stack deploy
docker stack services recetaya     # REPLICAS 2/2 en microservicios, 1/1 en BDs
docker stack ps recetaya --filter desired-state=running --format "table {{.Name}}\t{{.Node}}\t{{.CurrentState}}"
```

Opcional: abrir el visualizador en `http://<ManagerPublicIp>:8081`.

## 3. IE6: pipeline CI/CD en acción (2:00 a 3:00)

Terminal local, con un cambio en código (por ejemplo, el texto de un mensaje de log en `RecetaService`). Los cambios solo en `.md` o `docs/` no disparan el pipeline (`paths-ignore`):

```bash
git checkout master
git commit -am "feat: cambio para demo CI/CD" && git push
```

En GitHub Actions, mostrar el grafo de jobs: `test` (6 módulos) → `docker` (push a Docker Hub) / `provision` (CloudFormation) → `deploy-lambda` / `deploy-swarm` → `smoke-test`. Abrir los logs de `deploy-swarm` (`docker stack deploy`) y de `smoke-test` ("OK: reserva asincrona, descuento unico al dispensar y liberacion al anular").

Para comprobar que quedó funcional en la nube:

```bash
curl -i <API_ENDPOINT>/api/recetas          # 401 sin token: responde el sistema desplegado
docker service ps recetaya_ms-recetas         # (SSH) las tareas nuevas usan la imagen :<sha del commit>
```

> El pipeline tarda varios minutos. Graba el push y corta a cuando termina.

## 4. IE8: escalado dinámico (3:00 a 3:40)

```bash
./scripts/scale.sh ms-recetas 4      # hacia arriba: 4 réplicas repartidas en los 2 nodos
docker service ps recetaya_ms-recetas --filter desired-state=running
curl -s -o /dev/null -w "%{http_code}\n" <API_ENDPOINT>/api/recetas    # sigue respondiendo (401)
./scripts/scale.sh ms-recetas 1      # hacia abajo
docker service ls
```

Postman (environment AWS): `3.2 Listar recetas` → 200 durante el escalado.

## 5. IE9: decisiones técnicas del Swarm (3:40 a 4:20)

Explicar sobre `docker-stack.yml`:
- **Escalabilidad**: servicios stateless con réplicas; la routing mesh y la VIP balancean la carga.
- **Disponibilidad**:
  - `restart_policy`, healthchecks y réplicas en nodos distintos.
  - Rolling update `start-first` con `failure_action: rollback`.
  - Managers en número impar (Raft).
- **Mantenibilidad / seguridad**:
  - BDs fijadas al manager porque su volumen es local.
  - Docker Secrets.
  - Overlay cifrada.
  - Límites de CPU y memoria más `MaxRAMPercentage`.
  - Imágenes versionadas por SHA para poder hacer rollback.

## 6. IE11: la cola SQS (4:20 a 4:55)

Consola AWS → SQS → `recetaya-receta-emitida`: mostrar *Redrive policy* (DLQ, 3 intentos), *visibility timeout* 180 s y long polling. Mostrar en `infra/cloudformation.yml` el recurso `RecetaEmitidaQueue`.

> "La cola desacopla la emisión de la receta de la reserva de stock: si Inventario está caído, la receta igual se emite y el evento espera en la cola. Si falla tres veces, pasa a la DLQ, que es nuestro punto de monitoreo."

## 7. IE12: API Gateway protegiendo el backend (4:55 a 5:35)

Consola → API Gateway → `recetaya-api`: ruta `ANY /api/{proxy+}`, integración HTTP hacia EC2 con *parameter mapping* (`X-Origin-Verify`, `remove X-Auth-*`) y throttling del stage.

```bash
curl -i <API_ENDPOINT>/api/recetas                       # 401: JWT requerido (gateway Spring)
curl -i http://<ManagerPublicIp>:8080/api/recetas        # 403: acceso directo bloqueado
```

Postman (AWS): login → token → `3.2 Listar recetas` (200).

## 8. IE13: función serverless integrada (5:35 a 6:15)

Mostrar `lambda-reserva-stock/src/main/java/.../ReservaStockHandler.java` (SQSEvent → `RECETA_EMITIDA` reserva con `POST /api/reservas`, `RECETA_ANULADA` libera; partial batch response) y en la consola Lambda el trigger SQS.

```bash
aws lambda invoke --function-name recetaya-reserva-stock --cli-binary-format raw-in-base64-out \
    --payload file://lambda-reserva-stock/events/sqs-receta-emitida.json out.json && cat out.json
# {"batchItemFailures":[]}
aws logs tail /aws/lambda/recetaya-reserva-stock --since 5m   # "Reserva receta=1 sucursal=1 -> RESERVADA" (o YA_EXISTIA si ya estaba)
```

> "La Lambda es idempotente: si SQS reintenta el mismo mensaje, la reserva ya existe y no descuenta dos veces."

## 9. IE14: productor → cola → consumidor de extremo a extremo (6:15 a 6:55)

Postman (AWS), en orden:
1. `2.6 Consultar stock` → anotar la cantidad, por ejemplo 50.
2. `3.1 Emitir receta` (5 unidades) → 201. `ms-recetas` publica `RECETA_EMITIDA` en SQS.

Luego, en la terminal:

```bash
docker service logs recetaya_ms-recetas --since 2m | grep "EVENTO RECETA_EMITIDA"   # (SSH) messageId
aws logs tail /aws/lambda/recetaya-reserva-stock --since 2m | grep "Reserva receta"
```

3. `2.6 Consultar stock` → **45**. La Lambda reservó el stock al emitir.
4. `4.1 Dispensar receta` → 201 con `"operacionStock": "RESERVA_CONSUMIDA"`. `4.4 Consultar reserva` → `CONSUMIDA`.
5. `2.6 Consultar stock` → **sigue en 45**.
   > "El stock se descuenta una sola vez: al emitir. Al dispensar se consume la reserva. Si la farmacia dispensara antes de que llegue el evento, se descuenta en ese momento (`DESCUENTO_DIRECTO`) y el evento tardío se ignora."
6. `3.5 Emitir receta a anular` (2 unidades) → el stock baja a 43. `3.6 Anular receta` → `RECETA_ANULADA` → la Lambda libera la reserva → `2.6` vuelve a **45** (log: "Liberación receta=2 -> LIBERADA").

Opcional: SQS → *Send and receive messages* → *Poll* para mostrar las métricas `NumberOfMessagesSent/Received` en la pestaña *Monitoring*.

## 10. IE15: prueba completa en condiciones reales (6:55 a 7:30)

```bash
./scripts/scale.sh api-gateway 3 && ./scripts/scale.sh ms-recetas 3   # (SSH)
```

Postman (AWS) → **Run collection** completa (registro, login, inventario, recetas, anulación, dispensación, reserva y casos 401/403/404/409; cada request tiene su `pm.test`). Todo en verde mientras hay varias réplicas. Volver a mostrar el log de la Lambda y la DLQ vacía:

```bash
aws sqs get-queue-attributes --queue-url "$(aws cloudformation describe-stacks --stack-name recetaya \
   --query "Stacks[0].Outputs[?OutputKey=='DeadLetterQueueUrl'].OutputValue" --output text)" \
   --attribute-names ApproximateNumberOfMessages
```

## 11. Cierre (7:30 a 7:45)

> "Construimos imágenes optimizadas, un clúster Swarm escalable, un pipeline que prueba, publica, provisiona y despliega solo, y una arquitectura orientada a eventos con SQS y Lambda detrás de API Gateway. Gracias."

Después de grabar: `./infra/destroy.sh` (o *End Lab*) para no consumir crédito.

---

### Checklist IE → minuto

| IE | Qué se muestra | Min. |
|---|---|---|
| IE2 | `docker compose up`, `ps`, Postman local | 0:20 |
| IE3 | compose vs stack, `deploy-stack.sh`, `stack services` | 1:10 |
| IE6 | push → Actions → nube funcional | 2:00 |
| IE8 | `scale.sh` arriba/abajo + curl | 3:00 |
| IE9 | decisiones del `docker-stack.yml` | 3:40 |
| IE11 | cola SQS + DLQ en consola | 4:20 |
| IE12 | API Gateway, 401 vs 403 directo | 4:55 |
| IE13 | código Lambda + invoke + logs | 5:35 |
| IE14 | receta → SQS → Lambda → reserva → dispensar sin doble descuento → anular libera | 6:15 |
| IE15 | colección completa con réplicas | 6:55 |
| IE16/17 | estructura intro-desarrollo-cierre, audio limpio | todo |

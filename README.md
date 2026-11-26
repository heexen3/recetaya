# RecetaYa

Sistema de gestión digital de recetas médicas para una cadena de farmacias, construido con microservicios en **Java Spring Boot**, **PostgreSQL** y **Docker**.

El diseño prioriza **disponibilidad, escalabilidad y mantenibilidad**: la emisión de recetas no depende de que Inventario esté disponible, porque la reserva de stock se hace de forma asíncrona.

## Arquitectura

| Servicio | Responsabilidad | Puerto | BD (puerto en host) |
|---|---|---|---|
| `api-gateway` | Punto único de entrada, enrutamiento inverso y validación de JWT | 8080 | N/A |
| `ms-auth` | Usuarios, roles (Médico, Farmacéutico) y emisión de JWT | 8081 | `db-auth` (5431) |
| `ms-recetas` | Emisión, consulta y estados de recetas; publica los eventos "receta emitida" y "receta anulada" | 8082 | `db-recetas` (5432) |
| `ms-inventario` | Catálogo de medicamentos, sucursales, stock por sucursal y reservas de stock por receta | 8083 | `db-inventario` (5433) |
| `ms-dispensacion` | Registro de entregas; consume la reserva de stock y marca la receta como dispensada | 8084 | `db-dispensacion` (5434) |

Principios:
- Una base de datos por microservicio (sin esquemas compartidos).
- **API Gateway con JWT**: Todo el tráfico externo ingresa por el puerto `8080`. El Gateway valida el token JWT emitido por `ms-auth`, rechaza peticiones no autorizadas (`401`) e inyecta las cabeceras `X-Auth-User` y `X-Auth-Role` hacia los servicios internos.
- Procesos síncronos: login, consultas y dispensación. Proceso asíncrono: reserva de stock tras emitir una receta. `ms-recetas` publica `RECETA_EMITIDA` en **Amazon SQS** y la función **AWS Lambda** `lambda-reserva-stock` reserva el stock en `ms-inventario`.

### Reserva de stock: se descuenta una sola vez

`ms-inventario` guarda una **reserva por receta** (`/api/reservas`) con estado `RESERVADA`, `CONSUMIDA` o `LIBERADA`. Cada operación es idempotente por receta y transaccional (todos los medicamentos o ninguno), así que un reintento de SQS no descuenta dos veces.

| Momento | Quién | Efecto en el stock | Reserva |
|---|---|---|---|
| Emitir receta | Lambda (evento `RECETA_EMITIDA`) | Descuenta lo recetado | `RESERVADA` |
| Dispensar | `ms-dispensacion` → `POST /api/reservas/receta/{id}/consumir` | **No vuelve a descontar**. Solo ajusta la diferencia si se entrega otra cantidad, o mueve el stock si se entrega en otra sucursal | `CONSUMIDA` (`operacionStock: RESERVA_CONSUMIDA`) |
| Dispensar sin reserva previa (la Lambda aún no procesó el evento o no hay cola) | `ms-dispensacion` | Descuenta en ese momento. El evento que llegue después se ignora | `CONSUMIDA` (`operacionStock: DESCUENTO_DIRECTO`) |
| Anular receta | Lambda (evento `RECETA_ANULADA`) | Devuelve lo reservado | `LIBERADA`. Si se anula antes de que llegue la reserva, queda `LIBERADA` y un `RECETA_EMITIDA` tardío no reserva |
| Anular o liberar una receta ya dispensada | — | Nada | `409 Conflict` |

En local (`docker compose up`) el publicador por defecto solo escribe el evento en el log, así que la dispensación hace `DESCUENTO_DIRECTO`. Con `docker-compose.sqs-local.yml` (ElasticMQ) y la Lambda, o en AWS, la reserva la hace la Lambda.

Limitaciones conocidas:
- La receta no indica sucursal, así que la Lambda reserva en `SUCURSAL_ID_DEFAULT` (1).
- Si falla marcar la receta como dispensada después de consumir la reserva, no hay compensación automática.
- En la nube, **AWS API Gateway (HTTP API)** es la entrada pública HTTPS (throttling, CORS, logs) delante del gateway Spring desplegado en un clúster **Docker Swarm** sobre EC2.

## Stack

Java 21 · Spring Boot 3.3.5 · Spring Cloud Gateway (2023.0.3) · Spring Data JPA / Hibernate · Bean Validation · Lombok · Spring Security · JJWT (0.12.6) · PostgreSQL 16 · Maven · Docker / Docker Compose / Docker Swarm · AWS (SQS, Lambda, API Gateway, EC2, CloudFormation) · GitHub Actions · JUnit 5 / Mockito

## Estructura del repositorio

```
recetaya/
├── docker-compose.yml            # entorno local (solo publica el gateway :8080)
├── docker-compose.debug.yml      # override: expone puertos internos para depurar
├── docker-compose.sqs-local.yml  # override: SQS local (ElasticMQ) para probar el productor
├── docker-stack.yml              # despliegue en Docker Swarm
├── .env.example                  # variables y secretos (copiar a .env)
├── postman_collection.json
├── scripts/                      # swarm-init, swarm-join-worker, deploy-stack, scale
├── infra/                        # cloudformation.yml, provision.sh, destroy.sh (AWS Learner Lab)
├── .github/workflows/ci-cd.yml   # pipeline CI/CD
├── docs/GUION-VIDEO.md           # guion del video EP3
├── api-gateway/                  # Spring Cloud Gateway + JWT + X-Origin-Verify
├── ms-auth/  ms-recetas/  ms-inventario/  ms-dispensacion/
│   ├── Dockerfile  .dockerignore  pom.xml
│   └── src/main/java/...  src/test/java/...
└── lambda-reserva-stock/         # función serverless (AWS Lambda, Java 21)
```

## Requisitos

- Docker y Docker Compose
- Para ejecutar sin Docker: JDK 21 y Maven 3.9+ (y un PostgreSQL accesible)

## Cómo ejecutar (local con Docker Compose)

```bash
git clone <url-del-repositorio>
cd recetaya
cp .env.example .env        # edita DB_PASSWORD y JWT_SECRET (openssl rand -base64 48)
docker compose up --build   # o: docker compose up -d --build --wait
```

El punto único de entrada del sistema queda disponible en:
- **API Gateway**: `http://localhost:8080`

Las bases de datos y los microservicios **ya no publican puertos en el host**: solo son accesibles dentro de la red interna `recetaya-net` (el tráfico externo debe pasar por el Gateway, que valida el JWT). Para depurar con los puertos 8081-8084 y 5431-5434 expuestos:

```bash
docker compose -f docker-compose.yml -f docker-compose.debug.yml up --build
```

Para detener y borrar datos: `docker compose down -v`.

### Configuración y secretos

Ninguna clave está escrita en el código. Todo se toma de variables de entorno (archivo `.env`, que está en `.gitignore`; ver `.env.example`) o, en Docker Swarm, de **Docker Secrets** montados en `/run/secrets` (`spring.config.import=optional:configtree:/run/secrets/`).

| Variable | Uso |
|---|---|
| `DB_USER`, `DB_PASSWORD` | Credenciales PostgreSQL |
| `JWT_SECRET` | Clave HMAC compartida por `ms-auth` y `api-gateway` (≥ 32 caracteres) |
| `DOCKERHUB_USER`, `TAG` | Nombre/versión de las imágenes en Docker Hub |
| `EVENTOS_PUBLICADOR` | `log` (por defecto) o `sqs` |
| `SQS_QUEUE_URL`, `AWS_REGION` | Cola Amazon SQS del evento "receta emitida" |
| `JPA_SHOW_SQL` | `true` para ver el SQL en consola (por defecto `false`) |

### Imágenes Docker

Cada microservicio tiene un `Dockerfile` multi-stage: compila con `maven:3.9.16-eclipse-temurin-21-alpine` usando caché de dependencias de BuildKit, extrae el jar en capas (`jarmode=tools`) y lo ejecuta sobre `eclipse-temurin:21.0.13.1_2-jre-alpine` con usuario **no-root**, `JAVA_OPTS` con `-XX:MaxRAMPercentage=75.0` y `HEALTHCHECK` contra `/actuator/health`. Cada servicio tiene su `.dockerignore`.

### Tests

```bash
cd ms-recetas && mvn verify      # repetir en cada módulo
```

Pruebas unitarias con JUnit 5 + Mockito (servicios, JWT, validación de rol, publicador SQS) y un test de contexto por servicio sobre H2 en memoria (perfil `test`).

## API (Acceso centralizado vía API Gateway en puerto 8080)

Todas las rutas requieren la cabecera `Authorization: Bearer <token>`, excepto las rutas públicas de autenticación (`/api/auth/registro` y `/api/auth/login`).

**Autorización por rol**: el Gateway propaga el rol del JWT en la cabecera `X-Auth-Role` (y elimina esa cabecera si la envía el cliente). Los microservicios responden `403 Forbidden` si el rol no corresponde:

| Operación | Rol requerido |
|---|---|
| `POST /api/recetas` (emitir) y `PATCH /api/recetas/{id}/anular` | `MEDICO` |
| `POST /api/dispensaciones` (y el `PATCH /api/recetas/{id}/dispensar` interno) | `FARMACEUTICO` |

### Rutas disponibles en el Gateway:

| Microservicio | Ruta | Métodos | Auth requerida |
|---|---|---|---|
| `ms-auth` | `/api/auth/registro` | POST | No (Pública) |
| `ms-auth` | `/api/auth/login` | POST | No (Pública) |
| `ms-auth` | `/api/auth/usuarios/**` | GET, DELETE | Sí (JWT) |
| `ms-recetas` | `/api/recetas/**` | GET, POST, PATCH | Sí (JWT) |
| `ms-inventario`| `/api/medicamentos/**` | GET, POST, PUT, DELETE | Sí (JWT) |
| `ms-inventario`| `/api/sucursales/**` | GET, POST, PUT, DELETE | Sí (JWT) |
| `ms-inventario`| `/api/stock/**` | GET, PUT | Sí (JWT) |
| `ms-inventario`| `/api/reservas/**` | GET, POST | Sí (JWT) |
| `ms-dispensacion` | `/api/dispensaciones/**` | GET, POST | Sí (JWT) |

Errores devueltos: `401` falta o token inválido, `403` rol sin permiso, `404` recurso inexistente, `409` conflicto de estado o stock insuficiente, `400` validación; formato `{"error": "..."}`.

## Despliegue en Docker Swarm

Archivos: `docker-stack.yml` y `scripts/` (`swarm-init.sh`, `swarm-join-worker.sh`, `deploy-stack.sh`, `scale.sh`).

### 1. Publicar las imágenes en Docker Hub

Swarm no construye imágenes: cada nodo las descarga del registry.

```bash
docker login
docker compose build                 # etiqueta ${DOCKERHUB_USER}/recetaya-<servicio>:${TAG}
docker compose push
```

(En el pipeline CI/CD esto lo hace GitHub Actions.)

### 2. Crear el clúster

En el nodo **manager**:

```bash
./scripts/swarm-init.sh               # o: ./scripts/swarm-init.sh <IP_PRIVADA_DEL_MANAGER>
```

El script imprime los comandos `docker swarm join` para workers y managers. Para ver los tokens de nuevo: `docker swarm join-token worker` o `docker swarm join-token manager`.

### 3. Añadir nodos

**Worker** (en cada máquina worker):

```bash
./scripts/swarm-join-worker.sh <IP_MANAGER> <TOKEN_WORKER>
```

**Manager adicional**: usa el mismo script con el token de `docker swarm join-token -q manager`. Usa un número impar de managers (1, 3 o 5) para mantener el quórum de Raft: con 3 managers el clúster tolera la caída de 1.

Verifica en el manager con `docker node ls`. Entre nodos deben estar abiertos los puertos `2377/tcp`, `7946/tcp+udp`, `4789/udp` y el protocolo ESP (IP 50), porque la red overlay va cifrada.

### 4. Desplegar el stack

```bash
cp .env.example .env    # DOCKERHUB_USER, TAG, DB_USER, DB_PASSWORD, JWT_SECRET
./scripts/deploy-stack.sh
docker stack services recetaya
docker stack ps recetaya
```

`deploy-stack.sh` crea los Docker Secrets (`recetaya_db_user`, `recetaya_db_password` y `recetaya_jwt_secret`) si no existen y ejecuta `docker stack deploy --with-registry-auth`. El Gateway queda en `http://<IP-de-cualquier-nodo>:8080`, gracias a la routing mesh. El visualizador opcional queda en `:8081`.

### 5. Escalar

```bash
./scripts/scale.sh ms-recetas 4       # hacia arriba
./scripts/scale.sh ms-recetas 1       # hacia abajo
# equivalente: docker service scale recetaya_ms-recetas=4
```

### Decisiones de diseño del stack

- **Escalabilidad**: los microservicios y el Gateway son stateless, con `replicas: 2` (configurable con `MS_REPLICAS` y `GATEWAY_REPLICAS`). Se escalan en caliente y la routing mesh y el DNS interno de Swarm balancean la carga entre réplicas.
- **Disponibilidad**:
  - `restart_policy` reinicia las tareas caídas.
  - `HEALTHCHECK` saca de rotación las réplicas no sanas.
  - Las réplicas se reparten entre nodos.
  - `update_config` hace un rolling update de una réplica a la vez, con `order: start-first` (sin downtime) y `failure_action: rollback`.
- **Datos**: cada PostgreSQL tiene 1 réplica, fijada al manager (`placement: node.role == manager`), porque su volumen es local a ese nodo.
- **Seguridad**:
  - Las claves viajan como Docker Secrets, no como variables de entorno.
  - La red overlay `backend` va cifrada.
  - Solo el Gateway publica un puerto.
  - Los contenedores corren como usuario no-root.
- **Recursos**: `limits`/`reservations` de memoria y CPU, junto con `MaxRAMPercentage`, evitan que una JVM acapare el nodo.

## Nube (AWS) y CI/CD

Todo está pensado para **AWS Academy Learner Lab**: usa `LabRole`, `LabInstanceProfile` y `vockey` y no crea roles IAM.

| Componente | Dónde | Documentación |
|---|---|---|
| Cola SQS `recetaya-receta-emitida` + DLQ | `infra/cloudformation.yml` | [infra/README.md](infra/README.md) |
| Lambda `recetaya-reserva-stock` | `lambda-reserva-stock/` | [lambda-reserva-stock/README.md](lambda-reserva-stock/README.md) |
| API Gateway HTTP API (`ANY /api/{proxy+}`) | `infra/cloudformation.yml` | ver abajo |
| EC2 manager + worker (Docker Swarm) | `infra/cloudformation.yml` | sección Docker Swarm |
| Pipeline | `.github/workflows/ci-cd.yml` | ver abajo |

**API Gateway como protección del backend**:
- Es la única URL pública que se entrega, con HTTPS.
- Aplica límites de tasa (throttling de 50 req/s y ráfaga de 100) y CORS, y registra logs de acceso en CloudWatch.
- Elimina cualquier `X-Auth-Role`/`X-Auth-User` que envíe el cliente.
- Agrega la cabecera secreta `X-Origin-Verify`. El gateway Spring responde `403` a toda petición que llegue directo a la IP de EC2 sin esa cabecera (`ORIGIN_VERIFY_SECRET`).
- Después, el gateway Spring valida el JWT y cada microservicio valida el rol.

**Pipeline CI/CD** (push a `master`/`main` o ejecución manual; los PR solo corren `test`):

1. `test`: `mvn verify` de los 6 módulos (matriz).
2. `docker`: build y push de las 5 imágenes a Docker Hub (`<usuario>/recetaya-<servicio>:<sha>` y `:latest`).
3. `provision`: `infra/provision.sh`, que sube el jar de la Lambda a S3 y ejecuta `aws cloudformation deploy` (SQS, DLQ, Lambda, API Gateway, EC2 y security group).
4. `deploy-lambda`: `aws lambda update-function-code` + `publish-version`.
5. `deploy-swarm`: por SSH al manager, crea `.env`, hace `docker login` y ejecuta `scripts/deploy-stack.sh` con `TAG=<sha>`; espera a que converjan las réplicas.
6. `smoke-test`: comprueba `401` sin token, `403` al entrar directo a EC2 y el flujo **receta → SQS → Lambda → stock reservado → dispensación sin segundo descuento → anulación que libera la reserva**.

**Secrets de GitHub** (*Settings → Secrets and variables → Actions*):

| Secret | Valor |
|---|---|
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, `AWS_REGION` | Learner Lab → *AWS Details* → *AWS CLI* (región `us-east-1`) |
| `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN` | Usuario y *Personal access token* de Docker Hub |
| `EC2_SSH_KEY` | Contenido de `labsuser.pem` (Learner Lab → *AWS Details* → *Download PEM*) |
| `EC2_HOST` | Opcional: IP del manager (por defecto se toma de la salida del stack) |
| `DB_PASSWORD`, `JWT_SECRET` | Claves de la aplicación (se convierten en Docker Secrets) |
| `ORIGIN_VERIFY_SECRET` | Secreto compartido API Gateway → gateway Spring (`openssl rand -hex 24`) |
| `LAMBDA_SERVICE_PASSWORD` | Password del usuario de servicio `svc.lambda` que usa la Lambda |

> ⚠️ **Las credenciales del Learner Lab vencen cuando termina la sesión (~4 h).** Antes de cada push o demo: *Start Lab*, copiar de nuevo `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` y `AWS_SESSION_TOKEN` en los secrets y volver a ejecutar el workflow (*Actions → CI/CD RecetaYa → Run workflow*). Con credenciales vencidas el job `provision` falla con `ExpiredToken`.

## Pruebas con Postman (Colección Incluida)

El proyecto incluye la colección oficial en el archivo [`postman_collection.json`](./postman_collection.json) con todas las peticiones listas para ejecutar a través del API Gateway (`http://localhost:8080`).

### 1. Cómo importar la colección
1. Abre **Postman**.
2. Haz clic en el botón **Import** (esquina superior izquierda, o atajo `Ctrl + O`).
3. Arrastra el archivo `postman_collection.json` a la ventana de Postman (o haz clic en *Upload Files* y selecciónalo).
4. Confirma la importación. Verás la colección **`RecetaYa - API Endpoints (Gateway)`** en el panel izquierdo.

### 2. Gestión automática del Token JWT
- Al ejecutar la petición **`1.3 Login`**, Postman ejecuta un script de pruebas integrado que **captura automáticamente el token JWT** de la respuesta y lo asigna a la variable de colección `{{jwtToken}}`.
- Todas las peticiones posteriores de las carpetas 2 y 3 ya tienen configurado `Authorization: Bearer {{jwtToken}}` (las de dispensación usan `{{jwtTokenFarm}}`), por lo que **no necesitas copiar y pegar el token manualmente**.

### 3. Flujo guiado de pruebas (orden sugerido)

1. **1. Autenticación (`ms-auth`)**:
   - `1.1 Registro Médico`: Crea al usuario `dr.perez` con rol `MEDICO` (Retorna `201 Created`).
   - `1.2 Registro Farmacéutico`: Crea a `farm.garcia` con rol `FARMACEUTICO` (Retorna `201 Created`).
   - `1.3 Login`: Inicia sesión con `dr.perez` y almacena el token JWT (Retorna `200 OK`).
   - `1.4 Listar Usuarios`: Comprueba el acceso a rutas protegidas con token (Retorna `200 OK`).
   - `1.5 Login Farmacéutico`: Inicia sesión con `farm.garcia` y guarda su token en `{{jwtTokenFarm}}`, usado por la carpeta 4 (Retorna `200 OK`).

2. **2. Inventario (`ms-inventario`)**:
   - `2.1 Crear Sucursal`: Registra "Sucursal Centro" (Retorna `201 Created`).
   - `2.3 Crear Medicamento`: Registra "Paracetamol 500mg" con `id: 1` (Retorna `201 Created`).
   - `2.5 Fijar Stock en Sucursal`: Inicializa `50` unidades para el medicamento 1 en la sucursal 1 (Retorna `200 OK`).
   - `2.6 Consultar Stock Medicamento en Sucursal`: Verifica las `50` unidades disponibles (Retorna `200 OK`).

3. **3. Recetas (`ms-recetas`)**:
   - `3.1 Emitir Receta Médica`: Emite una receta para el paciente con `5` unidades de Paracetamol. Queda en estado `EMITIDA` (Retorna `201 Created`).
   - `3.3 Obtener Receta por ID`: Comprueba que la receta fue registrada con sus detalles (Retorna `200 OK`).
   - `3.4 Buscar Recetas por RUT Paciente`: Filtra por el RUT del paciente (Retorna `200 OK`).
   - `3.5 Emitir Receta a Anular`: Emite una segunda receta y guarda su id en `{{recetaAnularId}}` (Retorna `201 Created`).
   - `3.6 Anular Receta`: Solo `MEDICO`. Queda `ANULADA` y se publica `RECETA_ANULADA`, que libera la reserva (Retorna `200 OK`).

4. **4. Dispensación (`ms-dispensacion`)**:
   - `4.1 Dispensar Receta (Flujo Integrado)`: Registra la entrega en farmacia. El microservicio orquesta automáticamente:
     - Consume la reserva de stock de la receta en `ms-inventario`. Si la Lambda ya reservó, **no vuelve a descontar** (`operacionStock: RESERVA_CONSUMIDA`). Si no hay reserva (compose local sin cola), descuenta las `5` unidades en ese momento (`DESCUENTO_DIRECTO`).
     - Actualiza el estado de la receta a `DISPENSADA` en `ms-recetas`.
     - Guarda el registro histórico de la dispensación (Retorna `201 Created`).
   - `4.4 Consultar Reserva de Stock de la Receta 1`: la reserva queda `CONSUMIDA` (Retorna `200 OK`).
   - *Verificación*: Vuelve a ejecutar `2.6` (el stock queda en `45`: se descontó **una sola vez**, al emitir con la Lambda o al dispensar sin cola) y `3.3` (el estado de la receta ahora es `DISPENSADA`).

5. **5. Pruebas de Seguridad y Validaciones (Casos de Borde / Rúbrica)**:
   - `5.1 Petición Sin Token`: Verifica que el Gateway rechaza accesos sin JWT con `401 Unauthorized`.
   - `5.2 Dispensar Receta Ya Dispensada`: Intenta dispensar nuevamente la misma receta y verifica la respuesta de conflicto `409 Conflict`.
   - `5.3 Consultar Receta Inexistente`: Consulta un ID inválido y verifica la respuesta `404 Not Found`.
   - `5.4 Médico intenta dispensar`: Con el token del médico, verifica la respuesta `403 Forbidden` (solo `FARMACEUTICO` dispensa).
   - `5.5 Dispensar Receta Anulada`: verifica `409 Conflict` sin tocar el stock.

Cada request incluye un `pm.test` con el status esperado. Para correr la colección completa desde la terminal sobre una base limpia:

```bash
npx newman run postman_collection.json
```

### 4. Ejecución en lote (Collection Runner)
Para demostraciones o grabación del video de entrega:
1. Haz clic derecho sobre la colección **`RecetaYa - API Endpoints (Gateway)`** en Postman.
2. Selecciona **Run collection**.
3. Haz clic en **Run RecetaYa - API Endpoints (Gateway)** para ver todo el flujo ejecutarse en secuencia con resultados satisfactorios.

## Flujo Git

- `main`: versión estable.
- `develop`: integración.
- `feature/<nombre>`: una rama por funcionalidad (por ejemplo `feature/api-gateway`), que se une a `develop` mediante merge.
- Mensajes de commit descriptivos, por ejemplo `feat(gateway): agrega api-gateway con validacion jwt`.

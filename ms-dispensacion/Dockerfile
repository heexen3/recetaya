# syntax=docker/dockerfile:1.7
# ------------------------------------------------------------------
# ms-dispensacion - imagen multi-stage optimizada (IE1)
#  * Etapa 1: compila con Maven usando caché de dependencias (BuildKit)
#  * Etapa 2: extrae el jar en capas (dependencias / aplicación)
#  * Etapa 3: runtime JRE Alpine, usuario no-root y HEALTHCHECK
# ------------------------------------------------------------------

# ---------- Etapa 1: build ----------
FROM maven:3.9.16-eclipse-temurin-21-alpine AS build
WORKDIR /build
# Primero solo el pom: si no cambian las dependencias, esta capa se reutiliza
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests \
 && mv target/*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# ---------- Etapa 2: runtime ----------
FROM eclipse-temurin:21.0.13.1_2-jre-alpine

LABEL org.opencontainers.image.title="recetaya-ms-dispensacion" \
      org.opencontainers.image.source="https://github.com/heexen3/recetaya"

# Usuario sin privilegios (nunca ejecutar como root)
RUN addgroup -S spring && adduser -S -G spring -H spring
WORKDIR /app

# Capas ordenadas de menos a más cambiantes para maximizar la caché
COPY --from=build --chown=spring:spring /build/extracted/dependencies/ ./
COPY --from=build --chown=spring:spring /build/extracted/spring-boot-loader/ ./
COPY --from=build --chown=spring:spring /build/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=spring:spring /build/extracted/application/ ./

USER spring:spring

ENV SERVER_PORT=8084 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=50.0 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8084

HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
  CMD wget -qO- "http://127.0.0.1:${SERVER_PORT}/actuator/health" | grep -q '"status":"UP"' || exit 1

# exec: la JVM queda como PID 1 y recibe SIGTERM (apagado limpio en Swarm)
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]

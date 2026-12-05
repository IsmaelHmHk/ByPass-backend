# Etapa 1: compilación
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

# Etapa 2: imagen mínima y sin privilegios
FROM eclipse-temurin:25-jre
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN groupadd --system bypass && useradd --system --gid bypass bypass
COPY --from=build --chown=bypass:bypass /app/target/*.jar app.jar
USER bypass
EXPOSE 8080
# 200 = atiende (aunque sea con datos viejos); 503 = sin base de datos
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD curl -fsS http://localhost:8080/api/v1/estado/salud > /dev/null || exit 1
# El horario del día se guarda en memoria: con todos los GTFS de la Comunidad
# conviene dar al menos 768 MB al contenedor.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+UseSerialGC", "-jar", "app.jar"]

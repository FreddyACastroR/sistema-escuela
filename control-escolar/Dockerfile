# ---------- Etapa 1: compilar con Maven ----------
FROM maven:3.9-eclipse-temurin-17 AS compilacion
WORKDIR /proyecto
COPY pom.xml .
COPY src ./src
# La caché de Maven se conserva entre compilaciones para no volver a descargar las dependencias.
# sharing=locked: los tres servicios comparten la caché y la usan por turnos (evita descargas corruptas).
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B -ntp package -DskipTests

# ---------- Etapa 2: imagen de ejecución (solo el JRE y la aplicación) ----------
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=compilacion /proyecto/target/quarkus-app/ ./
USER 1001
EXPOSE 8083
CMD ["java", "-Djava.util.logging.manager=org.jboss.logmanager.LogManager", "-jar", "quarkus-run.jar"]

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

# openssl se usa al arrancar para generar el par de llaves del JWT.
RUN apt-get update && apt-get install -y --no-install-recommends openssl && rm -rf /var/lib/apt/lists/*

# Usuario sin privilegios y carpeta para las llaves del JWT.
RUN mkdir /llaves && chown 1001:0 /llaves /app && chmod 700 /llaves
USER 1001
EXPOSE 8081

# Al arrancar: si aún no existe el par de llaves RSA para firmar los tokens JWT, se genera.
# Las llaves viven en un volumen (/llaves): no están en la imagen ni en el repositorio.
CMD ["sh", "-c", "[ -f /llaves/privateKey.pem ] || (openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out /llaves/privateKey.pem && openssl pkey -in /llaves/privateKey.pem -pubout -out /llaves/publicKey.pem && chmod 600 /llaves/privateKey.pem); exec java -Djava.util.logging.manager=org.jboss.logmanager.LogManager -jar quarkus-run.jar"]

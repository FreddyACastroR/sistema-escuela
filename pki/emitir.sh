#!/bin/sh
# ======================================================================================
# Autoridad certificadora (CA) interna del Sistema Escuela.
#
# Se ejecuta una vez en cada "docker compose up", ANTES que los demás servicios, y termina.
#   1. Crea la CA (llave privada + certificado raíz) si todavía no existe.
#   2. Emite, firmado por esa CA, un certificado de servidor para cada servicio que abre un
#      canal de comunicación. Cada certificado lleva en subjectAltName los nombres con los que
#      se llega al servicio: su nombre en la red de Docker y "localhost".
#   3. Deja cada certificado en un volumen PROPIO de ese servicio, con su llave privada
#      legible solo por el usuario con el que corre ese servicio. Ningún servicio ve la llave
#      de otro, y ninguno ve la llave de la CA.
#   4. Copia el certificado público de la CA a ./certificados para poder instalarlo en el
#      navegador (así el candado sale sin advertencias).
#
# Es idempotente: si un certificado sigue vigente y con los mismos nombres, no se toca.
# Este contenedor corre SIN red (network_mode: none).
# ======================================================================================
set -eu

CA_DIR=/pki/ca
DIAS_CA=3650
DIAS_SERVIDOR=397
RENOVAR_SI_FALTAN_SEGUNDOS=2592000   # 30 días
EXTRA="${TLS_NOMBRES_EXTRA:-}"
ORGANIZACION="/O=Secundaria Demo/OU=Sistema Escuela"

mkdir -p "$CA_DIR"
chmod 700 "$CA_DIR"

if [ ! -s "$CA_DIR/ca.key" ] || [ ! -s "$CA_DIR/ca.crt" ]; then
    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:4096 -out "$CA_DIR/ca.key" 2>/dev/null
    chmod 400 "$CA_DIR/ca.key"
    openssl req -x509 -new -key "$CA_DIR/ca.key" -sha256 -days "$DIAS_CA" \
        -subj "$ORGANIZACION/CN=CA Sistema Escuela (demo)" \
        -addext "basicConstraints=critical,CA:TRUE,pathlen:0" \
        -addext "keyUsage=critical,keyCertSign,cRLSign" \
        -out "$CA_DIR/ca.crt"
    echo "[pki] CA creada: $(openssl x509 -in "$CA_DIR/ca.crt" -noout -subject -enddate | tr '\n' ' ')"
else
    echo "[pki] CA existente: $(openssl x509 -in "$CA_DIR/ca.crt" -noout -enddate)"
fi

# emitir <servicio> <uid> <gid> <subjectAltName>
emitir() {
    servicio=$1
    uid=$2
    gid=$3
    san=$4
    dir=/pki/$servicio
    [ -n "$EXTRA" ] && san="$san,$EXTRA"

    if [ ! -d "$dir" ]; then
        echo "[pki] ERROR: falta el volumen de $servicio en $dir" >&2
        exit 1
    fi

    if [ -s "$dir/tls.crt" ] && [ -s "$dir/tls.key" ] \
        && openssl verify -CAfile "$CA_DIR/ca.crt" "$dir/tls.crt" >/dev/null 2>&1 \
        && openssl x509 -in "$dir/tls.crt" -noout -checkend "$RENOVAR_SI_FALTAN_SEGUNDOS" >/dev/null 2>&1 \
        && [ "$(cat "$dir/.san" 2>/dev/null || true)" = "$san" ]; then
        echo "[pki] $servicio: certificado vigente ($san)"
    else
        rm -f "$dir/tls.key" "$dir/tls.crt"
        openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$dir/tls.key" 2>/dev/null
        openssl req -new -key "$dir/tls.key" -subj "$ORGANIZACION/CN=$servicio" -out "/tmp/$servicio.csr"
        {
            echo "basicConstraints=critical,CA:FALSE"
            echo "keyUsage=critical,digitalSignature,keyEncipherment"
            echo "extendedKeyUsage=serverAuth"
            echo "subjectAltName=$san"
        } > "/tmp/$servicio.ext"
        openssl x509 -req -in "/tmp/$servicio.csr" -CA "$CA_DIR/ca.crt" -CAkey "$CA_DIR/ca.key" \
            -CAcreateserial -sha256 -days "$DIAS_SERVIDOR" -extfile "/tmp/$servicio.ext" \
            -out "$dir/tls.crt" 2>/dev/null
        printf '%s' "$san" > "$dir/.san"
        echo "[pki] $servicio: certificado emitido ($san)"
    fi

    cp "$CA_DIR/ca.crt" "$dir/ca.crt"
    # La llave privada solo la puede leer el usuario con el que corre el servicio.
    chown -R "$uid:$gid" "$dir"
    chmod 550 "$dir"
    chmod 400 "$dir/tls.key"
    chmod 444 "$dir/tls.crt" "$dir/ca.crt" "$dir/.san"
}

#        servicio          uid   gid   nombres válidos para el certificado
emitir   moodle            33    33    "DNS:moodle,DNS:localhost,IP:127.0.0.1"
emitir   app-tutor         0     0     "DNS:app-tutor,DNS:localhost,IP:127.0.0.1"
emitir   api-backend       1001  0     "DNS:api-backend,DNS:localhost,IP:127.0.0.1"
emitir   adaptador         1001  0     "DNS:adaptador,DNS:localhost,IP:127.0.0.1"
emitir   control-escolar   1001  0     "DNS:control-escolar,DNS:localhost,IP:127.0.0.1"
emitir   rabbitmq          999   999   "DNS:rabbitmq,DNS:localhost,IP:127.0.0.1"

# Certificado público de la CA para instalarlo en el navegador (no es un secreto).
if [ -d /exportar ]; then
    cp "$CA_DIR/ca.crt" /exportar/ca-escuela.crt
    chmod 644 /exportar/ca-escuela.crt 2>/dev/null || true
    echo "[pki] Certificado de la CA copiado a certificados/ca-escuela.crt"
fi

echo "[pki] Listo."

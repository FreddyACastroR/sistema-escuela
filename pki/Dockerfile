# Autoridad certificadora (CA) interna de la prueba de concepto.
# Contenedor de un solo uso: emite los certificados TLS de cada servicio y termina.
FROM alpine:3.21
RUN apk add --no-cache openssl
COPY emitir.sh /usr/local/bin/emitir.sh
RUN chmod 755 /usr/local/bin/emitir.sh
CMD ["/usr/local/bin/emitir.sh"]

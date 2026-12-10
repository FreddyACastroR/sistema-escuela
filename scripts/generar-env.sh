#!/usr/bin/env bash
# Genera un archivo .env con secretos aleatorios (no los de ejemplo).
# Uso (Git Bash, Linux o macOS), desde la raíz del proyecto:   bash scripts/generar-env.sh
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -f .env ]; then
  echo "Ya existe un archivo .env. Bórralo o renómbralo si quieres generar uno nuevo." >&2
  exit 1
fi

secreto() { openssl rand -hex "$1"; }

sed \
  -e "s|^MOODLE_DB_PASSWORD=.*|MOODLE_DB_PASSWORD=$(secreto 12)|" \
  -e "s|^MOODLE_DB_ROOT_PASSWORD=.*|MOODLE_DB_ROOT_PASSWORD=$(secreto 12)|" \
  -e "s|^MOODLE_WS_TOKEN=.*|MOODLE_WS_TOKEN=$(secreto 16)|" \
  -e "s|^RABBITMQ_PASSWORD=.*|RABBITMQ_PASSWORD=$(secreto 12)|" \
  -e "s|^BACKEND_DB_PASSWORD=.*|BACKEND_DB_PASSWORD=$(secreto 12)|" \
  -e "s|^ADAPTADOR_API_KEY=.*|ADAPTADOR_API_KEY=$(secreto 16)|" \
  -e "s|^CONTROL_DB_PASSWORD=.*|CONTROL_DB_PASSWORD=$(secreto 12)|" \
  -e "s|^CONTROL_ESCOLAR_API_KEY=.*|CONTROL_ESCOLAR_API_KEY=$(secreto 16)|" \
  .env.example > .env

echo "Listo: se creó .env con secretos nuevos."
echo "Las contraseñas de demostración (MOODLE_ADMIN_PASSWORD, MOODLE_DEMO_PASSWORD, TUTOR_DEMO_PASSWORD)"
echo "quedaron con el valor de ejemplo para que las recuerden; cámbialas en .env si quieres."

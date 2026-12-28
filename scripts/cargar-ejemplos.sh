#!/usr/bin/env bash
# Carga semillas/: el catálogo de APU (plan 059) y, en una cuenta SUPER_ADMIN, los proyectos de ejemplo ya
# marcados como disponibles para copiar (plan 055). Se ejecuta una vez, con las migraciones aplicadas. Repetirlo
# no duplica ni pisa nada.
#
#   scripts/cargar-ejemplos.sh <correo> <psql con su conexión…>
#
#   scripts/cargar-ejemplos.sh admin@uce.edu.ec psql -h localhost -U propuestas -d propuestas
#   scripts/cargar-ejemplos.sh admin@uce.edu.ec docker exec -i mi-postgres psql -U propuestas -d propuestas
#   scripts/cargar-ejemplos.sh admin@uce.edu.ec kubectl exec -i deploy/postgres -- psql -U propuestas -d propuestas
#
# Con docker y kubectl hace falta -i: las semillas viajan por la entrada estándar. La clave, si se pide, va en
# PGPASSWORD o ~/.pgpass, nunca como argumento. Todo ocurre en una transacción: si algo falla no queda nada.
#
# Al final dice cuántos ejemplos se pueden copiar. Si uno no se vería, explica por qué y sale con 3.
set -euo pipefail

if [[ $# -lt 2 ]]; then
  sed -n '2,15p' "$0" >&2
  exit 2
fi
correo=$1
shift
if [[ ! $correo =~ ^[^[:space:]\'\\]+@[^[:space:]\'\\]+$ ]]; then
  echo "El primer argumento debe ser el correo de la cuenta." >&2
  exit 2
fi

semillas=("$(dirname "$0")"/../semillas/*.sql)
[[ -f ${semillas[0]} ]] || { echo "No hay semillas en semillas/." >&2; exit 1; }

# El COMMIT va al final del envío: si la conexión se corta a medias, PostgreSQL lo deshace todo.
{
  echo "BEGIN; SET LOCAL client_min_messages = notice; SET LOCAL ejemplos.cuenta = '$correo';"
  cat "${semillas[@]}"
  echo "COMMIT;"
  echo '\echo Carga terminada.'
} | "$@" -qX -v ON_ERROR_STOP=1

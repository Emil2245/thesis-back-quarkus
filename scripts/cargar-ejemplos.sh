#!/usr/bin/env bash
# Carga semillas/ejemplos/ en una cuenta SUPER_ADMIN: los proyectos de ejemplo, ya marcados como disponibles para
# copiar (planes 055 y 060). Se ejecuta una vez, después de scripts/cargar-catalogo.sh: cada insumo se enlaza con el
# de su base central y, sin ella, la carga falla. Repetirlo no duplica ni pisa nada.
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
source "$(dirname "$0")/enviar-sql.sh"

if [[ $# -lt 2 ]]; then
  sed -n '2,16p' "$0" >&2
  exit 2
fi
correo=$1
shift
if [[ ! $correo =~ ^[^[:space:]\'\\]+@[^[:space:]\'\\]+$ ]]; then
  echo "El primer argumento debe ser el correo de la cuenta." >&2
  exit 2
fi

semillas=("$(dirname "$0")"/../semillas/ejemplos/*.sql)
[[ -f ${semillas[0]} ]] || { echo "No hay archivos en semillas/ejemplos/." >&2; exit 1; }

# El COMMIT va al final del envío: si la conexión se corta a medias, PostgreSQL lo deshace todo.
{
  echo "SET client_encoding = 'UTF8'; BEGIN; SET LOCAL client_min_messages = notice; SET LOCAL ejemplos.cuenta = '$correo';"
  cat "${semillas[@]}"
  echo "COMMIT;"
} | enviar_sql "Carga terminada." "$@"

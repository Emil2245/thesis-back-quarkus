#!/usr/bin/env bash
# Carga semillas/catalogo/: las tres bases centrales de insumos y las plantillas de APU del sistema (plan 060). No es
# de ninguna cuenta. Se ejecuta con las migraciones aplicadas y antes que scripts/cargar-ejemplos.sh.
# Repetirlo no duplica nada, no pisa lo que cambió un administrador ni repone lo que borró.
#
#   scripts/cargar-catalogo.sh <psql con su conexión…>
#
#   scripts/cargar-catalogo.sh psql -h localhost -U propuestas -d propuestas
#   scripts/cargar-catalogo.sh docker exec -i mi-postgres psql -U propuestas -d propuestas
#   scripts/cargar-catalogo.sh kubectl exec -i deploy/postgres -- psql -U propuestas -d propuestas
#
# Con docker y kubectl hace falta -i: los datos viajan por la entrada estándar. La clave, si se pide, va en
# PGPASSWORD o ~/.pgpass, nunca como argumento. Todo ocurre en una transacción: si algo falla no queda nada.
set -euo pipefail
source "$(dirname "$0")/enviar-sql.sh"

if [[ $# -lt 1 ]]; then
  sed -n '2,13p' "$0" >&2
  exit 2
fi

# Por orden de nombre: la base central más antigua es la primera en la que se busca un insumo.
catalogo=("$(dirname "$0")"/../semillas/catalogo/*.sql)
[[ -f ${catalogo[0]} ]] || { echo "No hay archivos en semillas/catalogo/." >&2; exit 1; }

# El COMMIT va al final del envío: si la conexión se corta a medias, PostgreSQL lo deshace todo.
{
  echo "SET client_encoding = 'UTF8'; BEGIN; SET LOCAL client_min_messages = notice;"
  cat "${catalogo[@]}"
  echo "COMMIT;"
} | enviar_sql "Catálogo cargado." "$@"

#!/usr/bin/env bash
# Crea las tres cuentas de prueba: admin@uce.edu.ec (SUPER_ADMIN), john@uce.edu.ec y ana@gmail.com (plan 059).
# Se ejecuta con las migraciones aplicadas. Repetirlo no cambia una cuenta que ya existe. Si admin@uce.edu.ec ya
# existe y no es un SUPER_ADMIN activo y verificado, no crea nada y sale con 3.
#
#   scripts/cuentas-de-prueba.sh [--solo-admin] <psql con su conexión…>
#
#   scripts/cuentas-de-prueba.sh psql -h localhost -U propuestas -d propuestas
#   scripts/cuentas-de-prueba.sh docker exec -i mi-postgres psql -U propuestas -d propuestas
#   scripts/cuentas-de-prueba.sh kubectl exec -i deploy/postgres -- psql -U propuestas -d propuestas
#
# Con --solo-admin no crea ni toca a John y Ana.
#
# Con docker y kubectl hace falta -i. Las claves de prueba son públicas (docs/04-SEED-ESCENARIOS.md §1). Para
# dar otra al administrador, póngala en la variable SEED_ADMIN_PASSWORD, la misma que lee Core: viaja por la
# entrada estándar, nunca como argumento. En el perfil prod, Core no deja entrar al administrador con la pública.
# Con la variable, el usuario de psql necesita permiso CREATE en la base (instala y quita pgcrypto), y un servidor
# con log_statement=all escribiría la clave en su registro.
set -euo pipefail
source "$(dirname "$0")/enviar-sql.sh"

solo_admin=
mensaje="Cuentas de prueba creadas."
if [[ ${1:-} == --solo-admin ]]; then
  solo_admin=si
  mensaje="Administrador creado, sin las otras cuentas de prueba."
  shift
fi
# Una opción mal escrita no es el comando de psql.
if [[ $# -lt 1 || $1 == -* ]]; then
  sed -n '2,18p' "$0" >&2
  exit 2
fi

clave=${SEED_ADMIN_PASSWORD:-}
if [[ -n $clave ]]; then
  # La misma regla que PasswordPolicy. bcrypt ignora lo que pasa de 72 bytes.
  if [[ ${#clave} -lt 8 || ! $clave =~ [A-Za-z] || ! $clave =~ [0-9] || $(printf %s "$clave" | wc -c) -gt 72 ]]; then
    echo "SEED_ADMIN_PASSWORD debe tener al menos 8 caracteres, una letra y un número, y como mucho 72 bytes." >&2
    exit 2
  fi
  if [[ $clave == User123123 ]]; then
    echo "SEED_ADMIN_PASSWORD es una de las claves públicas de prueba." >&2
    exit 2
  fi
fi

# El COMMIT va al final del envío: si la conexión se corta a medias, no queda nada.
{
  echo "SET client_encoding = 'UTF8'; BEGIN; SET LOCAL client_min_messages = notice;"
  [[ -z $clave ]] || printf "SET LOCAL cuentas.clave_admin = '%s';\n" "${clave//\'/\'\'}"
  [[ -z $solo_admin ]] || echo "SET LOCAL cuentas.solo_admin = 'si';"
  cat "$(dirname "$0")/cuentas-de-prueba.sql"
  echo "COMMIT;"
} | enviar_sql "$mensaje" "$@"

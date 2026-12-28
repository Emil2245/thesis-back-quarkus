# Se incluye con «source» desde los scripts que cargan SQL; no se ejecuta solo.

# Manda a psql el SQL que llega por la entrada y sale con 0 solo si psql llegó a escribir la frase final. Sin esa
# comprobación, un envío cortado entre dos sentencias acaba bien: psql ve el final de la entrada, sale con 0 y
# PostgreSQL deshace la transacción que quedó sin COMMIT.
#
#   enviar_sql <frase final> <psql con su conexión…>
enviar_sql() {
  local final=$1 salida estado=0
  shift
  salida=$({ cat; echo "\\echo $final"; } | "$@" -qX -v ON_ERROR_STOP=1) || estado=$?
  [[ -z $salida ]] || printf '%s\n' "$salida"
  [[ $estado -eq 0 ]] || return "$estado"
  if [[ ${salida##*$'\n'} != "$final" ]]; then
    echo "El envío se cortó antes de terminar. Repita la orden: lo que ya esté cargado se respeta." >&2
    return 1
  fi
}

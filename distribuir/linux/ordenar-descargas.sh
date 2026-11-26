#!/usr/bin/env bash
source "$(dirname "$(readlink -f "$0")")/comun.sh"
echo "Primero se muestra lo que se va a hacer en $DESCARGAS, SIN mover nada:"
echo
"$PROGRAMA" organizar "$DESCARGAS" --simular
echo
echo "Ahora se ordenará de verdad (te pedirá confirmación: escribe s y pulsa Enter)."
"$PROGRAMA" organizar "$DESCARGAS"
pausa

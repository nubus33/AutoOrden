#!/usr/bin/env bash
source "$(dirname "$(readlink -f "$0")")/comun.sh"
echo "Devuelve los archivos de $DESCARGAS a donde estaban antes de ordenarlos."
echo
"$PROGRAMA" deshacer "$DESCARGAS"
pausa

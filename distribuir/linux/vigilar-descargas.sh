#!/usr/bin/env bash
source "$(dirname "$(readlink -f "$0")")/comun.sh"
echo "Vigilando $DESCARGAS"
echo "Deja esta ventana abierta (puedes minimizarla)."
echo "Cada archivo que descargues se ordenará solo."
echo "Escribe  salir  y pulsa Enter para terminar."
echo
"$PROGRAMA" vigilar "$DESCARGAS"
pausa

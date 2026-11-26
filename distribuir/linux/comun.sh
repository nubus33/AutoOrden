#!/usr/bin/env bash
# Funciones compartidas por los scripts de usuario (no hace falta ejecutarlo).
DIR="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"
PROGRAMA="$DIR/bin/AutoOrden"

# Carpeta de Descargas real del usuario: en un Linux en español suele ser ~/Descargas
if command -v xdg-user-dir >/dev/null && [ -d "$(xdg-user-dir DOWNLOAD)" ]; then
    DESCARGAS="$(xdg-user-dir DOWNLOAD)"
elif [ -d "$HOME/Descargas" ]; then
    DESCARGAS="$HOME/Descargas"
else
    DESCARGAS="$HOME/Downloads"
fi

pausa() {
    echo
    read -r -p "Pulsa Enter para cerrar..." _ || true
}

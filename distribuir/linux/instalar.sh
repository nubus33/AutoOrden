#!/usr/bin/env bash
# Instala AutoOrden solo para tu usuario (no necesita sudo):
#   - el programa en ~/.local/share/autoorden
#   - el comando "autoorden" en ~/.local/bin
#   - tres accesos en el menú de aplicaciones
set -euo pipefail
ORIGEN="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"
DESTINO="$HOME/.local/share/autoorden"
BIN="$HOME/.local/bin"
MENU="$HOME/.local/share/applications"

echo "Instalando AutoOrden en $DESTINO ..."
rm -rf "$DESTINO"
mkdir -p "$DESTINO" "$BIN" "$MENU"
cp -r "$ORIGEN"/. "$DESTINO"/
chmod +x "$DESTINO"/*.sh "$DESTINO"/bin/AutoOrden
ln -sf "$DESTINO/bin/AutoOrden" "$BIN/autoorden"

crear_acceso() {   # nombre-fichero  "Título"  "Descripción"  script
    cat > "$MENU/autoorden-$1.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=$2
Comment=$3
Exec="$DESTINO/$4"
Icon=folder-download
Terminal=true
Categories=Utility;
DESKTOP
}
crear_acceso vigilar  "AutoOrden: vigilar Descargas"      "Ordena cada descarga en cuanto termina" vigilar-descargas.sh
crear_acceso ordenar  "AutoOrden: ordenar Descargas ahora" "Ordena todo lo que ya hay en Descargas" ordenar-descargas.sh
crear_acceso deshacer "AutoOrden: deshacer"               "Devuelve los archivos a donde estaban"  deshacer.sh
command -v update-desktop-database >/dev/null && update-desktop-database "$MENU" 2>/dev/null || true

echo
echo "LISTO. Busca \"AutoOrden\" en el menú de aplicaciones."
echo "También puedes usarlo desde la terminal con el comando:  autoorden ayuda"
case ":$PATH:" in
    *":$BIN:"*) ;;
    *) echo "(Si el comando autoorden no se encuentra, cierra y vuelve a abrir la terminal.)" ;;
esac
echo
echo "Ya puedes borrar la carpeta que descomprimiste."

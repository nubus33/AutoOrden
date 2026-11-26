#!/usr/bin/env bash
# Quita AutoOrden. Tus archivos de Descargas NO se tocan.
rm -f "$HOME/.local/bin/autoorden" "$HOME"/.local/share/applications/autoorden-*.desktop
rm -rf "$HOME/.local/share/autoorden"
rm -f "$HOME/.config/autostart/autoorden-vigilar.desktop"
echo "AutoOrden desinstalado. Tus archivos no se han tocado."

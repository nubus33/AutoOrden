#!/usr/bin/env bash
# ==========================================================
#  Crea dist/AutoOrden-linux.tar.gz con el programa + Java incluido
#  para que cualquiera pueda usarlo en Linux sin instalar Java.
#  Hay que ejecutarlo EN LINUX (jpackage crea el programa para el
#  sistema en el que se ejecuta). Necesita un JDK 21 o superior.
#  Uso:  bash distribuir/crear_linux.sh
# ==========================================================
set -euo pipefail
cd "$(dirname "$0")/.."

# 1) Compilar el .jar si no existe
if [ ! -f target/autoorden.jar ]; then
    if command -v mvn >/dev/null; then
        echo "Compilando con Maven..."
        mvn -q package
    else
        echo "[ERROR] No existe target/autoorden.jar y Maven no está instalado."
        echo "        Compila antes con:  mvn package"
        exit 1
    fi
fi

# 2) Buscar jpackage (viene con el JDK)
JPACKAGE="${JAVA_HOME:+$JAVA_HOME/bin/}jpackage"
if ! command -v "$JPACKAGE" >/dev/null; then
    echo "[ERROR] No se encuentra jpackage. Instala un JDK 21+ o indica JAVA_HOME."
    exit 1
fi

# 3) Crear la aplicación con Java dentro
rm -rf dist/linux
mkdir -p dist/linux/entrada
cp target/autoorden.jar dist/linux/entrada/
echo "Creando AutoOrden con Java incluido (tarda un poco)..."
"$JPACKAGE" --type app-image --name AutoOrden --app-version 1.0 \
    --input dist/linux/entrada --main-jar autoorden.jar --main-class org.example.Main \
    --java-options "-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8" \
    --dest dist/linux
rm -rf dist/linux/entrada

# 4) Añadir los scripts para el usuario
cp distribuir/linux/*.sh distribuir/linux/LEEME.txt dist/linux/AutoOrden/
chmod +x dist/linux/AutoOrden/*.sh dist/linux/AutoOrden/bin/AutoOrden

# 5) Empaquetar
tar -czf dist/AutoOrden-linux.tar.gz -C dist/linux AutoOrden
echo
echo "LISTO: dist/AutoOrden-linux.tar.gz"
echo "Pásale ese archivo a quien quieras. Lo descomprime y ejecuta ./instalar.sh"

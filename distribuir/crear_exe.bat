@echo off
chcp 65001 >nul
REM ==========================================================
REM  Crea la carpeta dist\AutoOrden con AutoOrden.exe + Java incluido
REM  para que cualquiera pueda usarlo sin instalar nada.
REM  Antes: compila con Maven (package) para tener target\autoorden.jar
REM ==========================================================
cd /d "%~dp0.."

if not exist "target\autoorden.jar" (
    echo [ERROR] No existe target\autoorden.jar
    echo         En IntelliJ: panel Maven ^> Lifecycle ^> package
    pause
    exit /b 1
)

REM Buscar jpackage: primero en JAVA_HOME, si no en el JDK de IntelliJ
set "JPACKAGE=%JAVA_HOME%\bin\jpackage.exe"
if not exist "%JPACKAGE%" set "JPACKAGE=%USERPROFILE%\.jdks\openjdk-27\bin\jpackage.exe"
if not exist "%JPACKAGE%" (
    echo [ERROR] No se encuentra jpackage. Indica tu JDK en la variable JAVA_HOME.
    pause
    exit /b 1
)

if exist "dist" rmdir /s /q "dist"
mkdir "dist\entrada"
copy /y "target\autoorden.jar" "dist\entrada\" >nul

echo Creando AutoOrden.exe con Java incluido (tarda un poco)...
"%JPACKAGE%" --type app-image --name AutoOrden --app-version 1.0 ^
  --input "dist\entrada" --main-jar autoorden.jar --main-class org.example.Main ^
  --win-console --dest "dist"
if errorlevel 1 (
    echo [ERROR] jpackage ha fallado.
    pause
    exit /b 1
)
rmdir /s /q "dist\entrada"

REM Accesos directos para el usuario final
copy /y "distribuir\usuario\*.*" "dist\AutoOrden\" >nul

echo.
echo LISTO: carpeta dist\AutoOrden
echo Comprime esa carpeta en un .zip y pasasela a quien quieras.
pause

@echo off
chcp 65001 >nul
title AutoOrden - vigilando Descargas
echo Deja esta ventana abierta (puedes minimizarla).
echo Cada archivo que descargues se ordenara solo.
echo Escribe  salir  y pulsa Enter para terminar.
echo.
"%~dp0AutoOrden.exe" vigilar "%USERPROFILE%\Downloads"
pause

@echo off
chcp 65001 >nul
title AutoOrden - deshacer
echo Devuelve los archivos de Descargas a donde estaban antes de ordenarlos.
echo.
"%~dp0AutoOrden.exe" deshacer "%USERPROFILE%\Downloads"
pause

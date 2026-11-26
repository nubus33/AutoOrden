@echo off
chcp 65001 >nul
title AutoOrden - ordenar Descargas
echo Primero se muestra lo que se va a hacer, SIN mover nada:
echo.
"%~dp0AutoOrden.exe" organizar "%USERPROFILE%\Downloads" --simular
echo.
echo Ahora se ordenara de verdad (te pedira confirmacion: escribe s y pulsa Enter).
"%~dp0AutoOrden.exe" organizar "%USERPROFILE%\Downloads"
pause

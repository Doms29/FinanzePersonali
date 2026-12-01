@echo off
setlocal
cd /d "%~dp0"
REM Avvio senza console: il VBS lancia PowerShell in background.
start "" wscript.exe "%~dp0Avvia_Finanze.vbs"
exit /b 0

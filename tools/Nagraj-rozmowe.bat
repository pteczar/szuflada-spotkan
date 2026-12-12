@echo off
rem Uruchamia sonde nagrywania rozmowy. Wymaga telefonu podlaczonego kablem USB.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0record-call-probe.ps1"
echo.
pause

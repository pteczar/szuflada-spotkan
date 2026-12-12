@echo off
setlocal enabledelayedexpansion
rem Szuflada - sonda nagrywania rozmowy (bez zadnej dodatkowej aplikacji na telefonie).
rem Uruchamia wlasny demon Szuflady jako proces powloki, czeka na rozmowe, potem zbiera pliki.
rem Wymaga: telefon podlaczony kablem USB, debugowanie USB wlaczone.

set SERIAL=ZY22FD4CSR
set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
set OUTDIR=%USERPROFILE%\Desktop\callprobe

if not exist "%ADB%" (
  echo Nie znalazlem adb: %ADB%
  pause
  exit /b 1
)

"%ADB%" -s %SERIAL% get-state >nul 2>&1
if errorlevel 1 (
  echo Telefon %SERIAL% nie jest widoczny. Podlacz kabel i uruchom ponownie.
  pause
  exit /b 1
)

for /f "delims=" %%i in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd_HHmmss"') do set TS=%%i
set BASE=/sdcard/Documents/SzufladaProbe/call_!TS!

"%ADB%" -s %SERIAL% shell mkdir -p /sdcard/Documents/SzufladaProbe

set APK=
for /f "delims=" %%p in ('"%ADB%" -s %SERIAL% shell pm path pl.teczar.szuflada') do (
  set LINE=%%p
  set APK=!LINE:package:=!
)
if "!APK!"=="" (
  echo Nie widze zainstalowanej Szuflady na telefonie.
  pause
  exit /b 1
)

echo.
echo Aplikacja: !APK!
echo Plik wyjsciowy: !BASE!.wav
echo.
echo Otwieram okno nagrywania. Zadzwon, porozmawiaj okolo minuty, wroc do tego okna.
start "Szuflada - nagrywanie" cmd /k "%ADB%" -s %SERIAL% shell "CLASSPATH=!APK! app_process /system/bin pl.teczar.szuflada.call.CallDaemon !BASE!"
echo.
echo Nacisnij Enter, kiedy skonczysz rozmowe.
pause >nul

"%ADB%" -s %SERIAL% shell touch !BASE!.stop
timeout /t 5 >nul

if not exist "%OUTDIR%" mkdir "%OUTDIR%"
"%ADB%" -s %SERIAL% pull !BASE!.wav "%OUTDIR%\" 2>nul
"%ADB%" -s %SERIAL% pull !BASE%.json "%OUTDIR%\" 2>nul

echo.
echo Pliki w: %OUTDIR%
dir /b "%OUTDIR%"
echo.
echo Mozesz zamknac okno nagrywania.
pause

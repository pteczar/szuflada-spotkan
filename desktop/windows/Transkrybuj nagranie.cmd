@echo off
setlocal EnableExtensions DisableDelayedExpansion
chcp 65001 >nul 2>&1
set "PYTHONUTF8=1"
set "PYTHONIOENCODING=utf-8"
title Transkrybuj nagranie

rem Launcher dla Windows. Nie modyfikuje sciezki przekazanej przez Eksplorator:
rem kazdy argument jest brany w cudzyslow dopiero przy wywoaniu Pythona.

set "SCRIPT=%~dp0whisper_transcribe.py"
if not exist "%SCRIPT%" set "SCRIPT=%~dp0..\whisper_transcribe.py"

if not exist "%SCRIPT%" (
    echo Blad: nie znaleziono whisper_transcribe.py obok launchera.
    echo Oczekiwana lokalizacja: %~dp0whisper_transcribe.py
    echo Uruchom ponownie install-windows.ps1.
    pause
    exit /b 2
)

if "%~1"=="" (
    echo Uzycie: przeciagnij plik .m4a na ten skrot albo wybierz
    echo "Wyslij do -> Transkrybuj nagranie" w Eksploratorze.
    echo.
    echo Mozna tez uruchomic z wiersza polecen:
    echo   "%~nx0" "C:\sciezka\z polskimi znakami - nagranie.m4a"
    pause
    exit /b 2
)

set "PYEXE="
set "PYARGS="

if defined SZUFLADA_PYTHON if exist "%SZUFLADA_PYTHON%" (
    "%SZUFLADA_PYTHON%" -c "import sys" >nul 2>&1
    if not errorlevel 1 set "PYEXE=%SZUFLADA_PYTHON%"
)

if not defined PYEXE (
    py -3 -c "import sys" >nul 2>&1
    if not errorlevel 1 (
        set "PYEXE=py"
        set "PYARGS=-3"
    )
)

if not defined PYEXE (
    python -c "import sys" >nul 2>&1
    if not errorlevel 1 set "PYEXE=python"
)

if not defined PYEXE (
    python3 -c "import sys" >nul 2>&1
    if not errorlevel 1 set "PYEXE=python3"
)

if not defined PYEXE (
    echo Blad: nie znaleziono Pythona 3. Zainstaluj Python 3.10 lub nowszy
    echo ze strony https://www.python.org/downloads/windows/ i zaznacz
    echo "Add python.exe to PATH". Mozesz tez ustawic zmienna SZUFLADA_PYTHON
    echo na pelna sciezke python.exe.
    pause
    exit /b 4
)

"%PYEXE%" %PYARGS% -c "import sys; raise SystemExit(0 if sys.version_info >= (3,10) else 1)" >nul 2>&1
if errorlevel 1 (
    echo Blad: wykryty Python jest starszy niz 3.10.
    "%PYEXE%" %PYARGS% --version
    echo Zainstaluj Python 3.10+ i sprobuj ponownie.
    pause
    exit /b 4
)

set "ARGS="
:collect_args
if "%~1"=="" goto run_python
set ARGS=%ARGS% "%~1"
shift
goto collect_args

:run_python
"%PYEXE%" %PYARGS% "%SCRIPT%" %ARGS%
set "RC=%ERRORLEVEL%"

if not "%RC%"=="0" (
    echo.
    echo Transkrypcja nie powiodla sie. Kod wyjscia: %RC%.
    echo Poprzedni plik TXT, jesli istnial, pozostal nietkniety.
    echo Szczegoly i wskazowki znajduja sie powyzej.
    pause
)

exit /b %RC%

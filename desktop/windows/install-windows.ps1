#Requires -Version 5.1
<#
.SYNOPSIS
    Instaluje akcję „Transkrybuj nagranie” dla Windows (bez uprawnień administratora).

.DESCRIPTION
    Kopiuje launcher .cmd i skrypt whisper_transcribe.py do
    %LOCALAPPDATA%\Szuflada, dodaje skrót w „Wyślij do” (Send to) oraz
    opcjonalny wpis w menu kontekstowym plików .m4a w HKCU.
    Wszystkie zmiany dotyczą wyłącznie bieżącego użytkownika.

.PARAMETER Uninstall
    Usuwa skrót, wpis rejestru i folder %LOCALAPPDATA%\Szuflada.

.PARAMETER NoContextMenu
    Nie dodawaj wpisu w menu kontekstowym .m4a (tylko skrót „Wyślij do”).

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1 -Uninstall
#>
[CmdletBinding()]
param(
    [switch]$Uninstall,
    [switch]$NoContextMenu
)

$ErrorActionPreference = 'Stop'
$ProductName = 'Szuflada'
$LauncherName = 'Transkrybuj nagranie.cmd'
$ScriptName = 'whisper_transcribe.py'
$InstallDir = Join-Path $env:LOCALAPPDATA $ProductName
$LauncherPath = Join-Path $InstallDir $LauncherName
$ScriptPath = Join-Path $InstallDir $ScriptName
$SourceDir = $PSScriptRoot
$RegistryKey = 'HKCU:\Software\Classes\SystemFileAssociations\.m4a\shell\SzufladaTranskrybuj'

function Remove-Installation {
    Write-Host 'Usuwanie akcji „Transkrybuj nagranie”…' -ForegroundColor Cyan

    if (Test-Path -LiteralPath $RegistryKey) {
        Remove-Item -LiteralPath $RegistryKey -Recurse -Force
        Write-Host "  Usunięto wpis menu kontekstowego: $RegistryKey" -ForegroundColor Green
    }

    try {
        $wsh = New-Object -ComObject WScript.Shell
        $sendTo = $wsh.SpecialFolders.Item('SendTo')
        $shortcutPath = Join-Path $sendTo 'Transkrybuj nagranie.lnk'
        if (Test-Path -LiteralPath $shortcutPath) {
            Remove-Item -LiteralPath $shortcutPath -Force
            Write-Host "  Usunięto skrót: $shortcutPath" -ForegroundColor Green
        }
    }
    catch {
        Write-Warning "Nie udało się usunąć skrótu z „Wyślij do”: $($_.Exception.Message)"
    }

    if (Test-Path -LiteralPath $InstallDir) {
        Remove-Item -LiteralPath $InstallDir -Recurse -Force
        Write-Host "  Usunięto folder: $InstallDir" -ForegroundColor Green
    }

    Write-Host 'Gotowe. Pliki TXT i M4A nie zostały zmienione.' -ForegroundColor Green
}

function Install-Shortcut {
    $wsh = New-Object -ComObject WScript.Shell
    $sendTo = $wsh.SpecialFolders.Item('SendTo')
    if (-not (Test-Path -LiteralPath $sendTo)) {
        New-Item -ItemType Directory -Path $sendTo -Force | Out-Null
    }

    $shortcutPath = Join-Path $sendTo 'Transkrybuj nagranie.lnk'
    $shortcut = $wsh.CreateShortcut($shortcutPath)
    $shortcut.TargetPath = $LauncherPath
    $shortcut.WorkingDirectory = $InstallDir
    $shortcut.Description = 'Transkrypcja nagrania M4A lokalnym Whisperem (Szuflada)'
    $shortcut.IconLocation = "$env:SystemRoot\System32\imageres.dll,102"
    $shortcut.WindowStyle = 1
    $shortcut.Save()

    Write-Host "  Skrót „Wyślij do”: $shortcutPath" -ForegroundColor Green
}

function Install-ContextMenu {
    try {
        New-Item -Path $RegistryKey -Force | Out-Null
        Set-Item -LiteralPath $RegistryKey -Value 'Transkrybuj nagranie (Szuflada)'
        New-ItemProperty -LiteralPath $RegistryKey -Name 'Icon' `
            -Value "$env:SystemRoot\System32\imageres.dll,102" -PropertyType String -Force | Out-Null

        $commandKey = Join-Path $RegistryKey 'command'
        New-Item -Path $commandKey -Force | Out-Null
        $command = '"{0}" "%1"' -f $LauncherPath
        Set-Item -LiteralPath $commandKey -Value $command

        Write-Host "  Menu kontekstowe .m4a: $RegistryKey" -ForegroundColor Green
        Write-Host '  (Windows 11: może być widoczne pod „Pokaż więcej opcji”.)' -ForegroundColor DarkGray
    }
    catch {
        Write-Warning "Nie udało się dodać wpisu menu kontekstowego: $($_.Exception.Message)"
        Write-Warning 'Skrót w „Wyślij do” nadal działa.'
    }
}

if ($Uninstall) {
    Remove-Installation
    return
}

Write-Host ''
Write-Host '=== Transkrybuj nagranie — instalacja (Windows) ===' -ForegroundColor Cyan

$sourceLauncher = Join-Path $SourceDir $LauncherName
$sourceScript = Join-Path $SourceDir $ScriptName
if (-not (Test-Path -LiteralPath $sourceScript)) {
    $sourceScript = Join-Path (Split-Path -Parent $SourceDir) $ScriptName
}

if (-not (Test-Path -LiteralPath $sourceLauncher)) {
    throw "Brak pliku launchera: $sourceLauncher. Uruchom instalator z folderu desktop\windows."
}
if (-not (Test-Path -LiteralPath $sourceScript)) {
    throw "Brak pliku $ScriptName w $SourceDir ani w folderze nadrzędnym. Skopiuj go obok instalatora."
}

if (-not (Test-Path -LiteralPath $InstallDir)) {
    New-Item -ItemType Directory -Path $InstallDir -Force | Out-Null
}

Copy-Item -LiteralPath $sourceLauncher -Destination $LauncherPath -Force
Copy-Item -LiteralPath $sourceScript -Destination $ScriptPath -Force
Write-Host "  Zainstalowano w: $InstallDir" -ForegroundColor Green

Install-Shortcut
if (-not $NoContextMenu) {
    Install-ContextMenu
}
else {
    Write-Host '  Pominięto menu kontekstowe (-NoContextMenu).' -ForegroundColor DarkGray
}

$pythonInfo = 'nie znaleziono'
$py = Get-Command py -ErrorAction SilentlyContinue
if ($null -ne $py) {
    $version = & py -3 --version 2>&1
    if ($LASTEXITCODE -eq 0) { $pythonInfo = "$version (py -3)" }
}
else {
    $py = Get-Command python -ErrorAction SilentlyContinue
    if ($null -ne $py) {
        $version = & python --version 2>&1
        if ($LASTEXITCODE -eq 0) { $pythonInfo = "$version (python)" }
    }
}

$ffmpegInfo = 'nie znaleziono w PATH'
$ffmpeg = Get-Command ffmpeg -ErrorAction SilentlyContinue
if ($null -ne $ffmpeg) { $ffmpegInfo = $ffmpeg.Source }

Write-Host ''
Write-Host '=== Jak używać ===' -ForegroundColor Cyan
Write-Host '1. W Eksploratorze kliknij plik .m4a prawym przyciskiem.'
Write-Host '2. Wybierz „Wyślij do” → „Transkrybuj nagranie”'
Write-Host '   albo „Transkrybuj nagranie (Szuflada)” z menu kontekstowego.'
Write-Host '3. Poczekaj na zakończenie. Powstanie plik <nazwa>.txt obok nagrania.'
Write-Host ''
Write-Host 'Możesz też przeciągnąć M4A na skrót „Transkrybuj nagranie” w folderze:'
Write-Host "  $InstallDir"
Write-Host ''
Write-Host '=== Wykryte środowisko ===' -ForegroundColor Cyan
Write-Host "  Python: $pythonInfo"
Write-Host "  ffmpeg: $ffmpegInfo"
Write-Host ''
Write-Host '=== Wymagania, jeśli czegoś brakuje ===' -ForegroundColor Cyan
Write-Host '  py -3 -m pip install --user faster-whisper'
Write-Host '  lub'
Write-Host '  py -3 -m pip install --user openai-whisper'
Write-Host '  ffmpeg: https://www.gyan.dev/ffmpeg/builds/ (dodaj bin do PATH)'
Write-Host ''
Write-Host 'Model (domyślnie small) pobierze się przy pierwszym uruchomieniu.'
Write-Host 'Aby użyć innego modelu, uruchom skrypt bezpośrednio:'
Write-Host "  py -3 `"$ScriptPath`" `"C:\ścieżka\nagranie.m4a`" --model medium --compute-type int8"
Write-Host ''
Write-Host 'Pliki z Dysku Google muszą być pobrane lokalnie („Dostępne offline”).'
Write-Host 'W razie błędu launcher zatrzyma okno i pokaże komunikat po polsku.'
Write-Host ''
Write-Host 'Deinstalacja:' -ForegroundColor Cyan
Write-Host "  powershell -NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Uninstall"
Write-Host ''

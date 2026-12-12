param(
    [int]$AutoStopSeconds = 0,   # 0 = czekaj na Enter; >0 = nagraj tyle sekund i zakoncz (test)
    [string]$Serial = "ZY22FD4CSR"
)

$ErrorActionPreference = 'Continue'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$outDir = Join-Path $env:USERPROFILE 'Desktop\callprobe'
$pkg = 'pl.teczar.szuflada'

if (-not (Test-Path $adb)) { Write-Host "Nie znalazlem adb: $adb" -ForegroundColor Red; exit 1 }
$state = & $adb -s $Serial get-state 2>$null
if ($state -ne 'device') { Write-Host "Telefon $Serial nie jest widoczny. Podlacz kabel USB." -ForegroundColor Red; exit 1 }

# Sesja trafia tam, gdzie aplikacja jej szuka: files/calls/<czas>/.
# Dzieki temu po zakonczeniu rozmowy wpis powstaje sam, bez przenoszenia plikow.
$ts = Get-Date -Format 'yyyyMMdd_HHmmss'
$session = "/sdcard/Android/data/$pkg/files/calls/$ts"
& $adb -s $Serial shell mkdir -p "$session" | Out-Null

$apk = ((& $adb -s $Serial shell pm path $pkg) -join '') -replace 'package:', '' -replace "`r", ''
if (-not $apk) { Write-Host "Nie widze zainstalowanej Szuflady." -ForegroundColor Red; exit 1 }

Write-Host ""
Write-Host "Aplikacja : $apk"
Write-Host "Sesja     : $session"
Write-Host ""
Write-Host "Startuje nagrywanie. Zadzwon, porozmawiaj, wroc tutaj." -ForegroundColor Cyan

$inner = "CLASSPATH=$apk app_process /system/bin pl.teczar.szuflada.call.CallDaemon $session"
# nohup + setsid: the daemon must outlive this adb session, otherwise closing the window kills it
# before it can wrap the WAV (which is exactly what happened on the first real run).
& $adb -s $Serial shell "nohup setsid sh -c '$inner' >/dev/null 2>&1 &" | Out-Null
Start-Sleep -Seconds 3

$alive = & $adb -s $Serial shell "ps -A | grep -c CallDaemon" 2>$null
if (($alive -join '') -notmatch '[1-9]') {
    Write-Host "Demon nie wystartowal. Sprawdz debugowanie USB." -ForegroundColor Red
    exit 1
}

if ($AutoStopSeconds -gt 0) {
    Write-Host "Nagrywam $AutoStopSeconds s (tryb testowy)..."
    Start-Sleep -Seconds $AutoStopSeconds
} else {
    Read-Host "Nacisnij Enter po zakonczeniu rozmowy"
}

& $adb -s $Serial shell "touch $session/audio.stop" 2>$null | Out-Null
Start-Sleep -Seconds 5

if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
& $adb -s $Serial pull "$session/audio.wav" "$outDir\$ts.wav" 2>$null | Out-Null
& $adb -s $Serial pull "$session/call.json" "$outDir\$ts.json" 2>$null | Out-Null

# Gdy demon zginął przed domknięciem WAV, surowy PCM i tak się nada.
$wavLocal = Join-Path $outDir "$ts.wav"
if (-not (Test-Path $wavLocal)) {
    Write-Host "Brak WAV z telefonu - odtwarzam z PCM..." -ForegroundColor Yellow
    & $adb -s $Serial pull "$session/audio.pcm" "$outDir\$ts.pcm" 2>$null | Out-Null
    $pcmLocal = Join-Path $outDir "$ts.pcm"
    if ((Test-Path $pcmLocal) -and (Get-Command ffmpeg -ErrorAction SilentlyContinue)) {
        & ffmpeg -v error -y -f s16le -ar 48000 -ac 1 -i $pcmLocal $wavLocal
        Write-Host "Odtworzono $wavLocal" -ForegroundColor Green
    }
}

Write-Host ""
Write-Host "Otwieram Szuflade, zeby wpis powstal od razu..." -ForegroundColor Cyan
& $adb -s $Serial shell monkey -p $pkg -c android.intent.category.LAUNCHER 1 2>$null | Out-Null
Start-Sleep -Seconds 6

Write-Host ""
Write-Host "Kopia w $outDir (do transkrypcji na komputerze):" -ForegroundColor Green
Get-ChildItem $outDir | Sort-Object LastWriteTime -Descending | Select-Object -First 4 Name, Length | Format-Table -AutoSize
Write-Host "Wpis w Szufladzie powinien byc widoczny w bibliotece."

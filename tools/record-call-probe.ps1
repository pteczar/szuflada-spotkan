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

$ts = Get-Date -Format 'yyyyMMdd_HHmmss'
$base = "/sdcard/Documents/SzufladaProbe/call_$ts"
& $adb -s $Serial shell mkdir -p /sdcard/Documents/SzufladaProbe | Out-Null
& $adb -s $Serial shell "rm -f $base.*" | Out-Null

$apk = ((& $adb -s $Serial shell pm path $pkg) -join '') -replace 'package:', '' -replace "`r", ''
if (-not $apk) { Write-Host "Nie widze zainstalowanej Szuflady." -ForegroundColor Red; exit 1 }

Write-Host ""
Write-Host "Aplikacja : $apk"
Write-Host "Nagranie  : $base.wav"
Write-Host ""
Write-Host "Startuje nagrywanie. Zadzwon, porozmawiaj, wroc tutaj." -ForegroundColor Cyan

$daemonArgs = @('-s', $Serial, 'shell', "CLASSPATH=$apk app_process /system/bin pl.teczar.szuflada.call.CallDaemon $base")
$proc = Start-Process -FilePath $adb -ArgumentList $daemonArgs -PassThru -WindowStyle Minimized
Start-Sleep -Seconds 3

if ($AutoStopSeconds -gt 0) {
    Write-Host "Nagrywam $AutoStopSeconds s (tryb testowy)..."
    Start-Sleep -Seconds $AutoStopSeconds
} else {
    Read-Host "Nacisnij Enter po zakonczeniu rozmowy"
}

& $adb -s $Serial shell "touch $base.stop" 2>$null | Out-Null
Start-Sleep -Seconds 4

if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
& $adb -s $Serial pull "$base.wav" "$outDir\" 2>$null | Out-Null
& $adb -s $Serial pull "$base.json" "$outDir\" 2>$null | Out-Null

Write-Host ""
Write-Host "Pliki w $outDir :" -ForegroundColor Green
Get-ChildItem $outDir | Sort-Object LastWriteTime -Descending | Select-Object -First 4 Name, Length | Format-Table -AutoSize
Write-Host "Zamknij zminimalizowane okno adb, jesli zostalo otwarte."

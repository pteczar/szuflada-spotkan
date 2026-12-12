#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Watcher transkrypcji na Dysku — „kombajn" bez klikania.

Pilnuje folderu Google Drive for desktop i dla każdego nowego nagrania `.m4a`
bez aktualnego `.txt` uruchamia `whisper_transcribe.py` (lokalnie, bez chmury).
TXT powstaje obok nagrania, więc Drive sam wysyła go do folderu spotkania,
a aplikacja widzi transkrypt przy odświeżeniu.

Użycie:
    python watch_transcribe.py --once
    python watch_transcribe.py --interval 120

Zasady:
  * nigdy nie usuwa ani nie nadpisuje nagrań,
  * pomija pliki mniejsze niż 1 KB i pliki zmienione przed chwilą (jeszcze się synchronizują),
  * transkrybuje ponownie tylko wtedy, gdy TXT jest starszy od nagrania,
  * każdy przebieg i błąd trafia do `watcher.log`.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
import time
from datetime import datetime
from pathlib import Path

HERE = Path(__file__).resolve().parent
TRANSCRIBE = HERE / "whisper_transcribe.py"
LOG = HERE / "watcher.log"
DEFAULT_ROOT = Path(r"G:\My Drive\Szuflada Test")
DEFAULT_MODEL = "Systran/faster-whisper-large-v3"


def log(message: str) -> None:
    line = f"{datetime.now():%Y-%m-%d %H:%M:%S}  {message}"
    print(line, flush=True)
    with LOG.open("a", encoding="utf-8") as handle:
        handle.write(line + "\n")


def needs_transcript(audio: Path, settle_seconds: int) -> bool:
    # Plik może zniknąć między listowaniem a sprawdzeniem: Drive for Desktop
    # zmienia nazwy i przenosi pliki w trakcie przebiegu. Brak pliku to nie błąd.
    try:
        if audio.stat().st_size < 1024:
            return False
        if time.time() - audio.stat().st_mtime < settle_seconds:
            return False
        text = audio.with_suffix(".txt")
        if not text.exists():
            return True
        return text.stat().st_mtime < audio.stat().st_mtime
    except (FileNotFoundError, OSError):
        return False


def transcribe(audio: Path, model: str, language: str, device: str, compute: str) -> bool:
    log(f"start: {audio}")
    started = time.time()
    result = subprocess.run(
        [sys.executable, str(TRANSCRIBE), str(audio), "--model", model,
         "--language", language, "--device", device, "--compute-type", compute],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    took = time.time() - started
    if result.returncode == 0:
        log(f"gotowe ({took:.0f} s): {audio.name}")
        return True
    tail = (result.stderr or result.stdout or "").strip().splitlines()[-1:] or ["brak komunikatu"]
    log(f"błąd {result.returncode} ({took:.0f} s): {audio.name} — {tail[0][:200]}")
    return False


def sweep(root: Path, model: str, language: str, device: str, compute: str, settle_seconds: int, limit: int | None) -> int:
    if not root.exists():
        log(f"brak folderu: {root}")
        return 0
    done = 0
    for audio in sorted(root.rglob("*.m4a")):
        if needs_transcript(audio, settle_seconds):
            if transcribe(audio, model, language, device, compute):
                done += 1
            if limit is not None and done >= limit:
                break
    return done


def main() -> int:
    parser = argparse.ArgumentParser(description="Transkrybuj nowe nagrania z folderu Dysku.")
    parser.add_argument("--root", default=str(DEFAULT_ROOT), help="folder spotkań na Dysku")
    parser.add_argument("--language", default="auto", help="język nagrania albo auto (domyślnie auto)")
    parser.add_argument("--device", default="cuda", help="cuda albo cpu (domyślnie cuda, skrypt sam spada na CPU)")
    parser.add_argument("--compute-type", default="int8", help="typ obliczeń faster-whisper")
    parser.add_argument("--model", default=DEFAULT_MODEL, help="model Whispera (domyślnie large-v3)")
    parser.add_argument("--interval", type=int, default=120, help="przerwa między przebiegami w sekundach")
    parser.add_argument("--settle", type=int, default=45, help="ile sekund plik musi poleżeć, zanim go ruszę")
    parser.add_argument("--limit", type=int, default=None, help="maksymalnie tyle nagrań w jednym przebiegu")
    parser.add_argument("--once", action="store_true", help="jeden przebieg i wyjście")
    args = parser.parse_args()

    root = Path(args.root)
    log(f"watcher start: root={root} model={args.model} once={args.once}")
    if args.once:
        count = sweep(root, args.model, args.language, args.device, args.compute_type, args.settle, args.limit)
        log(f"przebieg zakończony, transkrypcji: {count}")
        return 0
    while True:
        sweep(root, args.model, args.language, args.device, args.compute_type, args.settle, args.limit)
        time.sleep(max(30, args.interval))


if __name__ == "__main__":
    raise SystemExit(main())

#!/bin/bash
# Transkrybuj nagranie — launcher macOS.
# Dwuklik w Finderze otwiera Terminal. Quick Action przekazuje ścieżki
# wybranych plików jako argumenty; wtedy launcher sam otwiera okno Terminala.
set -u

export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
export PYTHONUTF8=1
export PYTHONIOENCODING=utf-8

SCRIPT_DIR="$(cd -- "$(dirname -- "$0")" && pwd -P)"
SELF_PATH="$SCRIPT_DIR/$(basename -- "$0")"
PY_SCRIPT="$SCRIPT_DIR/whisper_transcribe.py"
if [ ! -f "$PY_SCRIPT" ]; then
    PY_SCRIPT="$SCRIPT_DIR/../whisper_transcribe.py"
fi

if [ ! -f "$PY_SCRIPT" ]; then
    printf 'Błąd: nie znaleziono whisper_transcribe.py obok launchera.\n'
    printf 'Oczekiwano: %s\n' "$SCRIPT_DIR/whisper_transcribe.py"
    printf 'Uruchom ponownie install-macos.sh.\n'
    [ -t 0 ] && read -r -p "Naciśnij Enter, aby zamknąć…" _
    exit 2
fi

# Gdy uruchamia nas Automator/Quick Action (brak tty), otwórz Terminal,
# żeby użytkownik widział postęp i komunikaty. W Terminalu ten warunek
# jest fałszywy, więc nie ma pętli.
if [ ! -t 0 ] && [ "${SZUFLADA_NO_TERMINAL:-0}" != "1" ]; then
    terminal_command="/bin/bash $(printf '%q' "$SELF_PATH")"
    for file_arg in "$@"; do
        terminal_command="$terminal_command $(printf '%q' "$file_arg")"
    done
    if /usr/bin/osascript - "$terminal_command" <<'APPLESCRIPT'
on run argv
    tell application "Terminal"
        activate
        do script (item 1 of argv)
    end tell
end run
APPLESCRIPT
    then
        exit 0
    fi
    # Brak GUI/AppleScript — działaj w tle, bez okna.
fi

find_python() {
    local candidate
    for candidate in \
        "${SZUFLADA_PYTHON:-}" \
        "$SCRIPT_DIR/.venv/bin/python3" \
        "$HOME/.venvs/whisper/bin/python3" \
        "$(command -v python3 2>/dev/null || true)" \
        "/opt/homebrew/bin/python3" \
        "/usr/local/bin/python3" \
        "/usr/bin/python3"
    do
        [ -n "$candidate" ] || continue
        [ -x "$candidate" ] || continue
        if "$candidate" -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 10) else 1)' >/dev/null 2>&1; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

PYTHON="$(find_python)" || {
    printf 'Błąd: nie znaleziono Pythona 3.10 lub nowszego.\n'
    printf 'Zainstaluj Python 3 (np. brew install python) albo ustaw SZUFLADA_PYTHON.\n'
    [ -t 0 ] && read -r -p "Naciśnij Enter, aby zamknąć…" _
    exit 4
}

if [ "$#" -eq 0 ]; then
    chosen="$(
        /usr/bin/osascript <<'APPLESCRIPT'
try
    set chosenFile to choose file with prompt "Wskaż nagranie M4A do transkrypcji" of type {"public.mpeg-4-audio"}
    return POSIX path of chosenFile
on error number -128
    return ""
end try
APPLESCRIPT
    )"
    if [ -z "$chosen" ]; then
        printf 'Nie wybrano pliku. Anulowano.\n'
        [ -t 0 ] && read -r -p "Naciśnij Enter, aby zamknąć…" _
        exit 2
    fi
    set -- "$chosen"
fi

status=0
for file_path in "$@"; do
    if [ ! -e "$file_path" ]; then
        printf 'Błąd: plik nie istnieje: %s\n' "$file_path"
        status=3
        continue
    fi
    printf '\n=== Transkrybuję: %s ===\n' "$file_path"
    "$PYTHON" "$PY_SCRIPT" "$file_path"
    rc=$?
    if [ "$rc" -ne 0 ]; then
        printf 'Nie udało się przetworzyć pliku (kod %s): %s\n' "$rc" "$file_path"
        status=$rc
    fi
done

if [ "$status" -eq 0 ]; then
    printf '\nGotowe.\n'
else
    printf '\nZakończono z błędem (kod %s). Poprzednie pliki TXT pozostały nietknięte.\n' "$status"
fi

if [ -t 0 ]; then
    printf '\nNaciśnij Enter, aby zamknąć to okno…'
    read -r _ || true
fi

exit "$status"

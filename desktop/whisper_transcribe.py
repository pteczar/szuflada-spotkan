#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Transkrybuj nagranie — lokalna transkrypcja M4A do TXT (Whisper).

Użycie:
    python whisper_transcribe.py "C:\\Nagrania\\2026-12-04_10-00_10-45 — Plan.m4a"

Wynik zapisywany jest obok nagrania, pod tą samą nazwą bazową z rozszerzeniem
``.txt``, jako UTF-8 bez BOM. Każdy niepusty segment Whispera daje jeden
wiersz w postaci::

    [HH:MM:SS.mmm] tekst

Skrypt nie wysyła audio ani tekstu do żadnej usługi zdalnej. Model Whispera
działa lokalnie; przy pierwszym użyciu faster-whisper może jednorazowo pobrać
wybrane wagi modelu z Hugging Face (audio nie opuszcza komputera).

Kody wyjścia:
    0   sukces, --dry-run lub --version
    2   błąd argumentów albo nieobsługiwane rozszerzenie (wymagane .m4a)
    3   plik nie istnieje, jest katalogiem, ma 0 B lub jest niedostępny
        lokalnie (typowy placeholder Drive for desktop)
    4   brak biblioteki Whisper albo błąd wczytania modelu
    5   błąd transkrypcji/dekodowania albo model nie zwrócił tekstu
    6   błąd zapisu TXT (uprawnienia, plik zajęty, brak miejsca)
  130   przerwanie przez użytkownika (Ctrl+C)

Bezpieczeństwo zapisu: treść powstaje w pliku tymczasowym
``<baza>.txt.tmp-<pid>`` w tym samym katalogu, jest sprawdzana, a następnie
atomowo podmieniana przez ``os.replace``. Każdy błąd przed podmianą pozostawia
wcześniejszy TXT nietknięty. Plik M4A nie jest w żaden sposób modyfikowany.
"""

from __future__ import annotations

import argparse
import importlib.metadata
import importlib.util
import math
import os
import shutil
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Iterator, Optional

VERSION = "1.0.0"

EXIT_OK = 0
EXIT_USAGE = 2
EXIT_FILE = 3
EXIT_ENGINE = 4
EXIT_TRANSCRIBE = 5
EXIT_WRITE = 6
EXIT_INTERRUPTED = 130

# Atrybuty Windows oznaczające plik zarządzany przez dostawcę chmury
# (Drive for desktop / OneDrive). Same w sobie nie są błędem — próbujemy
# odczytać nagłówek, co zwykle wymusza pobranie pliku.
_WINDOWS_CLOUD_ATTRIBUTES = 0x00001000 | 0x00040000 | 0x00400000


class UserError(Exception):
    """Błąd, który kończy program czytelnym komunikatem po polsku."""

    def __init__(self, code: int, message: str, detail: Optional[str] = None) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.detail = detail


@dataclass(frozen=True)
class Segment:
    start: Optional[float]
    end: Optional[float]
    text: str


def _configure_stdio() -> None:
    """Wymuś UTF-8 na konsoli, także gdy launcher tego nie zrobił."""
    for stream in (sys.stdout, sys.stderr):
        if stream is None:
            continue
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[attr-defined]
        except (AttributeError, ValueError, OSError):
            pass


def _module_available(name: str) -> bool:
    try:
        return importlib.util.find_spec(name) is not None
    except (ImportError, AttributeError, ValueError):
        return False


def _module_version(distribution: str) -> str:
    try:
        return importlib.metadata.version(distribution)
    except importlib.metadata.PackageNotFoundError:
        return "dostępny"
    except Exception:
        return "dostępny"


def format_timestamp(seconds: Optional[float]) -> str:
    """Zamień sekundy na HH:MM:SS.mmm (od początku wskazanego audio)."""
    try:
        value = float(seconds) if seconds is not None else 0.0
    except (TypeError, ValueError):
        value = 0.0
    if not math.isfinite(value) or value < 0.0:
        value = 0.0
    total_ms = int(round(value * 1000.0))
    hours, rest = divmod(total_ms, 3_600_000)
    minutes, rest = divmod(rest, 60_000)
    secs, millis = divmod(rest, 1_000)
    return f"{hours:02d}:{minutes:02d}:{secs:02d}.{millis:03d}"


def normalize_text(text: object) -> str:
    """Jedna linia na segment: sklej białe znaki, zachowaj polskie znaki."""
    if text is None:
        return ""
    value = str(text).replace("\u00a0", " ").replace("\r", " ").replace("\n", " ")
    return " ".join(value.split())


def _segment_field(segment: object, name: str) -> object:
    if isinstance(segment, dict):
        return segment.get(name)
    return getattr(segment, name, None)


def iter_segments(raw_segments: Iterable[object]) -> Iterator[Segment]:
    for raw in raw_segments:
        yield Segment(
            start=_segment_field(raw, "start"),  # type: ignore[arg-type]
            end=_segment_field(raw, "end"),  # type: ignore[arg-type]
            text=normalize_text(_segment_field(raw, "text")),
        )


def build_lines(segments: Iterable[Segment]) -> list[str]:
    """Zbuduj wiersze transkryptu; pomiń segmenty bez tekstu."""
    lines: list[str] = []
    for segment in segments:
        if not segment.text:
            continue
        lines.append(f"[{format_timestamp(segment.start)}] {segment.text}")
    return lines


def validate_audio(raw_path: str) -> Path:
    """Sprawdź istnienie, rozszerzenie i lokalną dostępność pliku M4A."""
    if not raw_path or not raw_path.strip():
        raise UserError(EXIT_USAGE, "Nie podano ścieżki do pliku M4A.")

    path = Path(raw_path).expanduser()

    if not path.exists():
        raise UserError(
            EXIT_FILE,
            f"Plik nie istnieje: {path}",
            "Sprawdź ścieżkę. Przy Dysku Google upewnij się, że plik jest "
            "pobrany lokalnie (w Dysk Google: „Dostępne offline”).",
        )
    if path.is_dir():
        raise UserError(EXIT_FILE, f"Wskazana ścieżka jest katalogiem, nie plikiem M4A: {path}")
    if path.suffix.lower() != ".m4a":
        raise UserError(
            EXIT_USAGE,
            f"Nieobsługiwany format pliku: „{path.name}”. Wymagany plik .m4a "
            "(nagranie z aplikacji Szuflada).",
        )

    try:
        stat_result = path.stat()
    except OSError as exc:
        raise UserError(
            EXIT_FILE,
            f"Nie można odczytać informacji o pliku: {path}",
            f"{type(exc).__name__}: {exc}",
        ) from exc

    if not path.is_file():
        raise UserError(EXIT_FILE, f"Wskazana ścieżka nie jest zwykłym plikiem: {path}")

    if stat_result.st_size == 0:
        raise UserError(
            EXIT_FILE,
            f"Plik ma 0 bajtów: {path.name}",
            "To typowy placeholder Drive for desktop — plik nie został pobrany "
            "na ten komputer. Otwórz Dysk Google, wybierz plik i ustaw "
            "„Dostępne offline”, poczekaj na pełne pobranie, po czym uruchom "
            "transkrypcję ponownie.",
        )

    cloud_attrs = getattr(stat_result, "st_file_attributes", 0)
    if os.name == "nt" and cloud_attrs & _WINDOWS_CLOUD_ATTRIBUTES:
        print(
            "Informacja: plik jest zarządzany przez dostawcę chmury. "
            "Próbuję pobrać jego początkowy fragment lokalnie…",
            file=sys.stderr,
        )

    try:
        with path.open("rb") as handle:
            sample = handle.read(8192)
    except OSError as exc:
        raise UserError(
            EXIT_FILE,
            f"Nie można odczytać pliku: {path.name}",
            "Najczęstsza przyczyna: plik z Dysku Google nie jest pobrany lokalnie "
            "(placeholder) albo brakuje uprawnień do odczytu. Ustaw plik jako "
            f"„Dostępne offline” i spróbuj ponownie. Szczegóły: {type(exc).__name__}: {exc}",
        ) from exc

    if not sample:
        raise UserError(
            EXIT_FILE,
            f"Plik jest pusty lub chwilowo niedostępny: {path.name}",
            "Pobierz plik z Dysku Google („Dostępne offline”) i spróbuj ponownie.",
        )
    if not any(sample):
        raise UserError(
            EXIT_FILE,
            f"Plik zawiera same zera: {path.name}",
            "To prawdopodobnie niedokończony placeholder Drive for desktop. "
            "Pobierz nagranie lokalnie i uruchom transkrypcję ponownie.",
        )

    return path


def transcript_target(audio: Path) -> Path:
    return audio.with_suffix(".txt")


def _fsync_directory(directory: Path) -> None:
    """Utrwal wpis katalogowy na POSIX; na Windows nie ma odpowiednika."""
    if os.name == "nt":
        return
    try:
        fd = os.open(str(directory), os.O_RDONLY | getattr(os, "O_DIRECTORY", 0))
    except OSError:
        return
    try:
        os.fsync(fd)
    except OSError:
        pass
    finally:
        os.close(fd)


def write_transcript(target: Path, lines: list[str]) -> None:
    """Zapisz TXT atomowo: temp + fsync + weryfikacja + os.replace."""
    data = "\n".join(lines) + "\n"
    temp_path = target.with_name(f"{target.name}.tmp-{os.getpid()}")

    try:
        with open(temp_path, "w", encoding="utf-8", newline="\n") as handle:
            handle.write(data)
            handle.flush()
            os.fsync(handle.fileno())

        with open(temp_path, "r", encoding="utf-8", newline="") as handle:
            if handle.read() != data:
                raise OSError("weryfikacja pliku tymczasowego nie powiodła się")

        os.replace(temp_path, target)
        _fsync_directory(target.parent)

        with open(target, "r", encoding="utf-8", newline="") as handle:
            if handle.read() != data:
                raise OSError("weryfikacja pliku docelowego nie powiodła się")
    except OSError as exc:
        try:
            temp_path.unlink()
        except OSError:
            pass
        raise UserError(
            EXIT_WRITE,
            f"Nie udało się zapisać transkryptu: {target}",
            "Poprzedni TXT (jeśli istniał) pozostał nietknięty. Sprawdź wolne "
            "miejsce, uprawnienia do folderu i czy plik nie jest otwarty w innym "
            f"programie. Szczegóły: {type(exc).__name__}: {exc}",
        ) from exc


class FasterWhisperBackend:
    name = "faster-whisper"

    def __init__(self, model: object, compute_type: str) -> None:
        self._model = model
        self._compute_type = compute_type

    def transcribe(self, audio: Path, language: Optional[str]) -> Iterable[object]:
        segments, _info = self._model.transcribe(  # type: ignore[attr-defined]
            str(audio),
            language=language,
            beam_size=5,
            vad_filter=False,
        )
        return segments


class OpenAIWhisperBackend:
    name = "openai-whisper"

    def __init__(self, model: object, compute_type: str) -> None:
        self._model = model
        self._compute_type = compute_type

    def transcribe(self, audio: Path, language: Optional[str]) -> Iterable[object]:
        device = str(getattr(self._model, "device", "cpu"))
        result = self._model.transcribe(  # type: ignore[attr-defined]
            str(audio),
            language=language,
            fp16=device.startswith("cuda"),
            verbose=False,
        )
        return result.get("segments", [])


def _resolve_language(raw: Optional[str]) -> Optional[str]:
    if raw is None:
        return None
    value = raw.strip()
    if not value or value.lower() == "auto":
        return None
    return value


def _is_gpu_runtime_error(exc: BaseException) -> bool:
    """Czy błąd oznacza brak bibliotek CUDA (typowe na komputerach bez GPU)?"""
    message = f"{type(exc).__name__}: {exc}".lower()
    markers = ("cublas", "cudnn", "cuda", "gpu", "no kernel image", "libcublas")
    return any(marker in message for marker in markers)


def _add_nvidia_dll_dirs() -> None:
    """Udostępnij CTranslate2 biblioteki cuBLAS/cuDNN z pakietów pip (nvidia-*-cu12).

    Bez tego GPU wygląda na sprawne (model się ładuje), ale pierwsze liczenie kończy się
    ``RuntimeError: Library cublas64_12.dll is not found`` i skrypt po cichu spada na CPU.
    """
    try:
        import nvidia.cublas  # type: ignore
        import nvidia.cudnn  # type: ignore
    except Exception:
        return
    for pkg in (nvidia.cublas, nvidia.cudnn):
        base = Path(pkg.__file__).resolve().parent
        for sub in ("bin", "lib"):
            directory = base / sub
            if directory.is_dir():
                os.environ["PATH"] = str(directory) + os.pathsep + os.environ.get("PATH", "")
                if hasattr(os, "add_dll_directory"):
                    try:
                        os.add_dll_directory(str(directory))
                    except Exception:
                        pass


def load_backend(model_name: str, device: str, compute_type: str) -> object:
    _add_nvidia_dll_dirs()
    """Wczytaj faster-whisper, a gdy go brak — openai-whisper."""
    faster_error: Optional[BaseException] = None
    try:
        from faster_whisper import WhisperModel

        print(
            f"Ładuję faster-whisper (model: {model_name}, urządzenie: {device}, "
            f"compute_type: {compute_type})…",
            file=sys.stderr,
        )
        try:
            model = WhisperModel(model_name, device=device, compute_type=compute_type)
        except Exception as exc:  # model, sterownik, brak miejsca, sieć
            if device != "cpu" and _is_gpu_runtime_error(exc):
                print(
                    "Informacja: ten komputer nie ma działających bibliotek CUDA. "
                    "Przełączam na CPU (int8).",
                    file=sys.stderr,
                )
                try:
                    model = WhisperModel(model_name, device="cpu", compute_type="int8")
                except Exception as cpu_exc:
                    raise UserError(
                        EXIT_ENGINE,
                        "Nie udało się wczytać modelu faster-whisper na CPU.",
                        f"Szczegóły: {type(cpu_exc).__name__}: {cpu_exc}",
                    ) from cpu_exc
            else:
                raise UserError(
                    EXIT_ENGINE,
                    "Nie udało się wczytać modelu faster-whisper.",
                    "Sprawdź nazwę modelu (np. small, medium), połączenie sieciowe "
                    "przy pierwszym pobieraniu wag, wolne miejsce na dysku oraz "
                    f"zgodność --device/--compute-type z tym komputerem. "
                    f"Szczegóły: {type(exc).__name__}: {exc}",
                ) from exc
        return FasterWhisperBackend(model, compute_type)
    except UserError:
        raise
    except Exception as exc:  # ImportError, brak biblioteki ctranslate2 itp.
        faster_error = exc

    openai_error: Optional[BaseException] = None
    try:
        import whisper  # type: ignore[import-not-found]

        resolved_device = device
        if device == "auto":
            try:
                import torch

                resolved_device = "cuda" if torch.cuda.is_available() else "cpu"
            except Exception:
                resolved_device = "cpu"

        print(
            f"Ładuję openai-whisper (model: {model_name}, urządzenie: {resolved_device})…",
            file=sys.stderr,
        )
        try:
            model = whisper.load_model(model_name, device=resolved_device)
        except Exception as exc:
            raise UserError(
                EXIT_ENGINE,
                "Nie udało się wczytać modelu openai-whisper.",
                "Sprawdź nazwę modelu, połączenie sieciowe przy pierwszym "
                f"pobieraniu wag i wolne miejsce. Szczegóły: {type(exc).__name__}: {exc}",
            ) from exc

        if compute_type not in ("auto", "default", ""):
            print(
                "Informacja: openai-whisper nie obsługuje --compute-type; "
                "parametr został pominięty.",
                file=sys.stderr,
            )
        return OpenAIWhisperBackend(model, compute_type)
    except UserError:
        raise
    except Exception as exc:
        openai_error = exc

    raise UserError(
        EXIT_ENGINE,
        "Brak działającej biblioteki Whisper (faster-whisper ani openai-whisper).",
        "Zainstaluj jedną z nich, np.:\n"
        "  py -3 -m pip install --user faster-whisper\n"
        "albo\n"
        "  py -3 -m pip install --user openai-whisper\n"
        "i upewnij się, że w PATH jest ffmpeg (dla openai-whisper). "
        f"Błąd faster-whisper: {type(faster_error).__name__}: {faster_error}; "
        f"błąd openai-whisper: {type(openai_error).__name__}: {openai_error}",
    )


def transcribe_to_lines(
    backend: object, audio: Path, language: Optional[str]
) -> tuple[list[str], int]:
    started = time.monotonic()
    raw_segments = backend.transcribe(audio, language)  # type: ignore[attr-defined]
    lines: list[str] = []
    seen = 0
    last_start: Optional[float] = None

    for segment in iter_segments(raw_segments):
        if not segment.text:
            continue
        lines.append(f"[{format_timestamp(segment.start)}] {segment.text}")
        seen += 1
        last_start = segment.start
        if seen % 25 == 0:
            _print_progress(seen, last_start)

    if seen and seen % 25 != 0:
        _print_progress(seen, last_start, final=True)
    elif seen:
        print(file=sys.stderr)

    elapsed = time.monotonic() - started
    print(
        f"Transkrypcja zakończona: {seen} segmentów z tekstem, {elapsed:.1f} s.",
        file=sys.stderr,
    )
    return lines, seen


def _print_progress(count: int, last_start: Optional[float], final: bool = False) -> None:
    message = f"Postęp: {count} segmentów, czas {format_timestamp(last_start)}"
    if sys.stderr.isatty():
        print(f"\r{message}", end="\n" if final else "", file=sys.stderr, flush=True)
    else:
        print(message, file=sys.stderr, flush=True)


def print_version() -> None:
    print(f"Transkrybuj nagranie {VERSION}")
    print(f"Python: {sys.version.split()[0]} ({sys.platform})")
    if _module_available("faster_whisper"):
        print(f"faster-whisper: {_module_version('faster-whisper')}")
    else:
        print("faster-whisper: niezainstalowany")
    if _module_available("whisper"):
        print(f"openai-whisper: {_module_version('openai-whisper')}")
    else:
        print("openai-whisper: niezainstalowany")
    ffmpeg = shutil.which("ffmpeg")
    print(f"ffmpeg: {ffmpeg if ffmpeg else 'nie znaleziono w PATH'}")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="whisper_transcribe.py",
        description=(
            "Transkrybuj lokalnie nagranie M4A z aplikacji Szuflada. "
            "Wynik: <ta sama nazwa bazowa>.txt w tym samym folderze, UTF-8 bez BOM."
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "Przykłady:\n"
            '  python whisper_transcribe.py "C:\\Nagrania\\2026-12-04_10-00_10-45 — Plan.m4a"\n'
            '  python whisper_transcribe.py nagranie.M4A --model medium --compute-type int8\n'
            '  python whisper_transcribe.py nagranie.m4a --dry-run\n'
            "\n"
            "Kody wyjścia: 0 sukces; 2 argumenty/rozszerzenie; 3 plik niedostępny;\n"
            "4 biblioteka/model; 5 transkrypcja; 6 zapis; 130 przerwano."
        ),
    )
    parser.add_argument("audio", nargs="?", help="ścieżka do pliku .m4a (w cudzysłowie, jeśli ma spacje)")
    parser.add_argument(
        "--model",
        default="large-v3",
        help="model Whispera: tiny, base, small, medium, large-v3 lub ścieżka (domyślnie: large-v3)",
    )
    parser.add_argument(
        "--language",
        default="auto",
        help="język nagrania (en, pl, …) albo „auto” — wykrywanie z nagrania (domyślnie: auto)",
    )
    parser.add_argument(
        "--device",
        default="auto",
        help="urządzenie: auto, cpu, cuda (domyślnie: auto)",
    )
    parser.add_argument(
        "--compute-type",
        default="default",
        help="typ obliczeń faster-whisper: default, auto, int8, int8_float16, float16, float32 "
        "(domyślnie: default; openai-whisper go ignoruje)",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="tylko sprawdź plik i ścieżkę wyniku, nie uruchamiaj modelu",
    )
    parser.add_argument(
        "--version",
        action="store_true",
        help="pokaż wersję i dostępność bibliotek, zakończ",
    )
    return parser


def run(args: argparse.Namespace) -> int:
    if args.version:
        print_version()
        return EXIT_OK

    audio = validate_audio(args.audio or "")
    target = transcript_target(audio)

    if args.dry_run:
        try:
            size = audio.stat().st_size
        except OSError:
            size = -1
        print("Tryb testowy (--dry-run): model nie zostanie uruchomiony.")
        print(f"Plik:    {audio}")
        print(f"Rozmiar: {size} B")
        print(f"Wynik:   {target}")
        if target.exists():
            print("Uwaga:   istniejący TXT zostanie zastąpiony po udanej transkrypcji.")
        available = []
        if _module_available("faster_whisper"):
            available.append(f"faster-whisper {_module_version('faster-whisper')}")
        if _module_available("whisper"):
            available.append(f"openai-whisper {_module_version('openai-whisper')}")
        print("Backend: " + (", ".join(available) if available else "brak (zainstaluj Whisper)"))
        print("Walidacja pliku zakończona powodzeniem.")
        return EXIT_OK

    language = _resolve_language(args.language)
    backend = load_backend(args.model, args.device, args.compute_type)

    if target.exists():
        print(
            f"Uwaga: istniejący plik TXT zostanie zastąpiony po udanej transkrypcji: {target}",
            file=sys.stderr,
        )

    try:
        lines, count = transcribe_to_lines(backend, audio, language)
    except UserError:
        raise
    except Exception as exc:
        # GPU bywa wykryte, ale bez bibliotek CUDA — wtedy liczy CPU.
        if args.device != "cpu" and _is_gpu_runtime_error(exc):
            print(
                "Informacja: brak bibliotek CUDA podczas transkrypcji. "
                "Powtarzam na CPU (int8).",
                file=sys.stderr,
            )
            backend = load_backend(args.model, "cpu", "int8")
            try:
                lines, count = transcribe_to_lines(backend, audio, language)
            except Exception as cpu_exc:
                raise UserError(
                    EXIT_TRANSCRIBE,
                    "Transkrypcja nie powiodła się również na CPU.",
                    f"Szczegóły: {type(cpu_exc).__name__}: {cpu_exc}",
                ) from cpu_exc
        else:
            raise UserError(
                EXIT_TRANSCRIBE,
                "Transkrypcja nie powiodła się.",
                "Możliwe przyczyny: uszkodzone lub niekompletne M4A, brak ffmpeg/PyAV, "
                "plik nadal będący placeholderem Dysku Google albo błąd modelu. "
                "Poprzedni TXT (jeśli istniał) nie został zmieniony. "
                f"Szczegóły: {type(exc).__name__}: {exc}",
            ) from exc
    except KeyboardInterrupt:
        raise
    if not lines:
        raise UserError(
            EXIT_TRANSCRIBE,
            "Model nie zwrócił żadnego tekstu — nie utworzono TXT.",
            "Nagranie może być puste, bardzo ciche albo uszkodzone. "
            "Poprzedni TXT (jeśli istniał) pozostał nietknięty.",
        )

    write_transcript(target, lines)
    print(f"Zapisano transkrypt: {target}")
    print(f"Segmentów: {count}")
    return EXIT_OK


def main(argv: Optional[list[str]] = None) -> int:
    _configure_stdio()
    parser = build_parser()
    args = parser.parse_args(argv)

    try:
        return run(args)
    except UserError as exc:
        print(f"BŁĄD: {exc.message}", file=sys.stderr)
        if exc.detail:
            print(exc.detail, file=sys.stderr)
        return exc.code
    except KeyboardInterrupt:
        print("\nPrzerwano. Plik TXT nie został zmieniony.", file=sys.stderr)
        return EXIT_INTERRUPTED
    except Exception as exc:  # nieoczekiwany błąd — nie zostawiaj śladu w TXT
        print(
            f"BŁĄD nieoczekiwany: {type(exc).__name__}: {exc}",
            file=sys.stderr,
        )
        print("Plik TXT nie został zmieniony.", file=sys.stderr)
        return EXIT_TRANSCRIBE


if __name__ == "__main__":
    sys.exit(main())

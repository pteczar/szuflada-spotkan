# Transkrypcja na komputerze

Aplikacja nie robi transkryptów i nie ma zamiaru. Nagrywa i porządkuje. Transkrypt powstaje
w `desktop/` na Windows, lokalnie, bez wysyłania audio gdziekolwiek.

## Elementy

- `desktop/whisper_transcribe.py` — właściwa transkrypcja (faster-whisper). Wynik: `<baza>.txt`
  obok nagrania, UTF-8 bez BOM, zapis atomowy przez `.tmp` i rename, więc przerwanie nie psuje
  poprzedniego pliku.
- `desktop/watch_transcribe.py` — demon, który co jakiś czas listuje Dysk i transkrybuje nowe
  pliki `.m4a`, którym brakuje `.txt`.
- `%LOCALAPPDATA%\Szuflada\Transkrybuj nagranie.cmd` — akcja z Eksploratora: przeciągasz plik
  i transkrypt robi się na miejscu.

## Ustawienia domyślne (od 12 grudnia 2026)

| Parametr | Wartość | Dlaczego |
|---|---|---|
| model | `large-v3` | najlepszy dla polskiego; turbo gubi odmianę i nazwiska |
| język | `auto` | wcześniej było na sztywno `pl`, co psuło angielskie nagrania |
| urządzenie | `cuda` | ze spadkiem na CPU, gdy karta zajęta |
| compute type | `int8` | jedyny sensowny na 4 GB VRAM przy large |

## Zmierzone czasy na tym sprzęcie

GTX 1050, 4 GB VRAM, Windows. Wycinek 2 minuty z angielskiego wywiadu:

| Model | Urządzenie | Czas wycinka |
|---|---|---|
| small | CPU int8 | 42,9 s |
| small | GPU int8 | 10,5 s |
| large-v3-turbo | GPU int8 | 15,9 s |

Cały 47-minutowy wywiad, model `large-v3`, GPU int8: **7 godzin 17 minut** (26 232 s). To nie
pomyłka. Karta Pascala nie ma wydajnego int8, więc large na niej jest praktycznie nieużywalny
do długich nagrań. Wniosek: przy dużych plikach `medium` albo `turbo`, a `large-v3` zostawić na
krótkie nagrania i noce.

## GPU na Pascalu: co trzeba wiedzieć

CTranslate2 ładuje model na kartę i nie zgłasza problemu, a wywala się dopiero przy pierwszym
liczeniu, jeśli brakuje `cublas64_12.dll`. Objaw: skrypt po cichu spada na CPU, a użytkownik
myśli, że GPU nie ma. Rozwiązanie: `nvidia-cublas-cu12` i `nvidia-cudnn-cu12` w tym samym
interpreterze, którym odpala się skrypt, plus wpis w PATH.

Druga pułapka: Pascal (compute capability 6.1) nie obsługuje `float16` ani `int8_float16`.
Dozwolone są `float32` i `int8`. Large w float32 nie zmieści się w 4 GB, więc zostaje int8.

Trzecia: watcher i skrypt muszą używać tego samego Pythona. Na tej maszynie były dwa (Hermesa
i systemowy 3.14) i biblioteki CUDA zainstalowały się tylko w jednym, co dało siedem godzin
zamiast kilkunastu minut. Sprawdzaj `sys.executable`, nie wierz flagom.

## Jak sprawdzić, czy naprawdę liczy na karcie

```bash
nvidia-smi --query-gpu=utilization.gpu,memory.used --format=csv,noheader
```

Przy `large-v3` int8 powinno być około 3,5 GB VRAM i wysokie wykorzystanie. Jeśli VRAM jest zajęte,
a obciążenie bliskie zeru, proces liczy na CPU.

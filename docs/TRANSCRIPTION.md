# Transcription on the computer

The app does not make transcripts and does not intend to. It records and organizes. The
transcript is created in `desktop/` on Windows, locally, without sending audio anywhere.

## Components

- `desktop/whisper_transcribe.py` — the actual transcription (faster-whisper). Output:
  `<baza>.txt` next to the recording, UTF-8 without BOM, atomic write via `.tmp` and rename, so
  an interruption does not corrupt the previous file.
- `desktop/watch_transcribe.py` — a daemon that periodically lists Drive and transcribes new
  `.m4a` files that are missing a `.txt`.
- `%LOCALAPPDATA%\Szuflada\Transkrybuj nagranie.cmd` — an Explorer action: you drag a file and the
  transcript is made in place.

## Default settings (since 12 December 2026)

| Parameter | Value | Why |
|---|---|---|
| model | `large-v3` | best for Polish; turbo loses inflection and surnames |
| language | `auto` | it used to be hardcoded to `pl`, which broke English recordings |
| device | `cuda` | with a fallback to CPU when the card is busy |
| compute type | `int8` | the only sensible one on 4 GB VRAM with large |

## Model choice for call recordings (12 December 2026)

`large-v3` (int8, CPU) returned **two lines from 32 s of real call speech** — twice: on the raw
48 kHz mono file and on the same file band-limited to 200–3400 Hz and resampled to 16 kHz. Re-running
the filtered file on `large-v3` **float32** gave the same two lines, so quantization is ruled out: this
particular audio defeats that model. `medium` (int8, CPU) read every attempt correctly, four
utterances, both speakers. So the failure is the model, not the band and not int8: do not "fix" a call
transcript by filtering the audio.

Consequence: call recordings go through `medium` unless a `large-v3` retry is worth the wait. Check a
new model against one real call before making it the default for calls — the meeting default above was
chosen on meetings, and it does not transfer.

## Measured times on this hardware

GTX 1050, 4 GB VRAM, Windows. A 2-minute excerpt from an English interview:

| Model | Device | Excerpt time |
|---|---|---|
| small | CPU int8 | 42.9 s |
| small | GPU int8 | 10.5 s |
| large-v3-turbo | GPU int8 | 15.9 s |

The whole 47-minute interview, model `large-v3`, GPU int8: **7 hours 17 minutes** (26,232 s).
This is not a mistake. A Pascal card has no efficient int8, so large on it is practically
unusable for long recordings. Conclusion: for large files use `medium` or `turbo`, and leave
`large-v3` for short recordings and nights.

## GPU on Pascal: what you need to know

CTranslate2 loads the model onto the card and reports no problem, and only crashes on the first
computation if `cublas64_12.dll` is missing. Symptom: the script silently falls back to CPU, and
the user thinks there is no GPU. Solution: `nvidia-cublas-cu12` and `nvidia-cudnn-cu12` in the
same interpreter that runs the script, plus an entry in PATH.

Second trap: Pascal (compute capability 6.1) does not support `float16` or `int8_float16`.
`float32` and `int8` are allowed. Large in float32 will not fit in 4 GB, so int8 is what
remains.

Third: the watcher and the script must use the same Python. On this machine there were two
(Hermes's and the system 3.14) and the CUDA libraries installed into only one, which gave seven
hours instead of a dozen or so minutes. Check `sys.executable`, do not trust flags.

## How to check whether it really computes on the card

```bash
nvidia-smi --query-gpu=utilization.gpu,memory.used --format=csv,noheader
```

With `large-v3` int8 there should be about 3.5 GB VRAM and high utilization. If VRAM is occupied
but the load is near zero, the process is computing on the CPU.

# Transcribe recording — local Whisper for Windows and macOS

> **Status of this release:** **Windows** is supported and tested. The macOS part is prepared for the
> future (`macos/`) but has never been run on a Mac — do not treat it as verified.

Desktop tool for the **Transkrybuj nagranie** action: you point it at an `.m4a` file recorded by the
Szuflada app and a local Whisper model writes `<same base name>.txt` next to it, UTF-8 without BOM,
one segment per line:

```text
[00:00:00.000] Ustalmy godzinę powrotu.
[00:00:03.480] Dobrze, sprawdzę rozkład jazdy.
```

Audio and text are never sent to any service. Transcription runs on the user's computer. The APK on
the tablet or phone does not transcribe.

## Contents

| File | Purpose |
|---|---|
| `whisper_transcribe.py` | shared CLI: M4A validation, Whisper, atomic TXT write |
| `windows/Transkrybuj nagranie.cmd` | Windows launcher for "Send to" and the context menu |
| `windows/install-windows.ps1` | Windows installer (no administrator rights) |
| `macos/Transkrybuj nagranie.command` | macOS launcher for Finder/Quick Action |
| `macos/install-macos.sh` | macOS installer: `~/Library/Scripts/Szuflada` + Quick Action |

## Requirements

- **Python 3.10+** (Windows: `py -3` or `python`; macOS: `python3`).
- **ffmpeg** in `PATH`:
  - Windows: for example a build from <https://www.gyan.dev/ffmpeg/builds/>, its `bin` directory
    added to `PATH`.
  - macOS: `brew install ffmpeg`.
  - faster-whisper uses PyAV, but ffmpeg is still recommended and required by openai-whisper and for
    diagnostics.
- **One Whisper library**:
  ```bash
  # Windows
  py -3 -m pip install --user faster-whisper
  # or
  py -3 -m pip install --user openai-whisper

  # macOS
  python3 -m pip install --user faster-whisper
  # or
  python3 -m pip install --user openai-whisper
  ```
  The script prefers `faster-whisper` (`WhisperModel`) and falls back to `openai-whisper`. The chosen
  backend is printed at the start.
- **Model**: the default is now `large-v3` (it was `small` before 2026-12-11; `small` stays available
  with `--model small`). `medium` gives good results on Polish; `large-v3` is the best on proper
  names but needs about 1.6 GB of VRAM in int8 or roughly 3 GB of RAM on CPU. The model is downloaded
  once on first run (from Hugging Face for faster-whisper, or from OpenAI for openai-whisper). Audio
  is not uploaded during this.
- Disk space: `small` is a few hundred MB, `medium` about 1.5 GB, `large-v3` about 2.9 GB.

Check:

```bash
python desktop/whisper_transcribe.py --version
```

The output shows the Python version, faster-whisper/openai-whisper availability and the ffmpeg path.
`--version` needs no M4A file.

## Windows — installation

In the `desktop\windows` folder:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1
```

The installer:

1. copies `Transkrybuj nagranie.cmd` and `whisper_transcribe.py` to `%LOCALAPPDATA%\Szuflada`,
2. creates a `Transkrybuj nagranie.lnk` shortcut in the "Send to" folder (`shell:sendto`),
3. adds a `Transkrybuj nagranie (Szuflada)` entry to the `.m4a` context menu under
   `HKCU\Software\Classes\SystemFileAssociations\.m4a\shell\...`,
4. prints the detected Python, ffmpeg and the next steps.

Everything runs in the user profile — **no administrator rights**. On Windows 11 the classic entry
may appear under **Show more options**.

To skip the context menu and keep only "Send to":

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1 -NoContextMenu
```

Uninstall:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1 -Uninstall
```

### Using it on Windows

1. Right-click an `.m4a` file.
2. Choose **Send to → Transkrybuj nagranie** or **Transkrybuj nagranie (Szuflada)**.
3. Wait. On failure a window opens with the message in Polish and the exit code. On success the window
   closes when done.

The launcher passes the path as a separate process argument, quoted, without altering characters.
Spaces, Polish letters and long dashes "—" work. The temporary and target TXT files are created in the
recording's folder.

Running from the command line (for example with another model):

```bat
cd /d "%LOCALAPPDATA%\Szuflada"
py -3 whisper_transcribe.py "C:\Drive\2026-12-04_10-00_10-45 — Plan.m4a" --model medium --compute-type int8
```

## macOS — installation

In the `desktop/macos` folder:

```bash
chmod +x install-macos.sh
./install-macos.sh
```

The installer:

1. copies the launcher and script to `~/Library/Scripts/Szuflada` and sets the execute bit on
   `.command`,
2. creates the Quick Action `~/Library/Services/Transkrybuj nagranie.workflow` (Automator, "Run Shell
   Script", input as arguments),
3. registers the workflow in Launch Services (`lsregister`) and validates the plist (`plutil -lint`),
4. prints instructions and the Python/ffmpeg state.

### Using it on macOS

1. In Finder select one or more `.m4a` files.
2. Right-click → **Quick Actions** → **Transkrybuj nagranie**.
3. Terminal opens with progress; when done the window waits for Enter.

You can also double-click `~/Library/Scripts/Szuflada/Transkrybuj nagranie.command`.
Without arguments it shows the system file picker (MPEG-4 audio filter).

The Quick Action is registered for `public.mpeg-4-audio` and `com.apple.m4a-audio`, so it appears for
`.m4a` (also `.M4A`). The launcher itself additionally checks the extension and rejects other files
with a readable message.

### "Open with"

The Quick Action is available under **Quick Actions** and can be given a keyboard shortcut in
**System Settings → Keyboard → Shortcuts → Services**. macOS does not treat a `.command` file as a
document app, so Finder usually does not list it under **Open with → Other** for `.m4a`. If it does
appear, you can pick it; in practice use the Quick Action.

The launcher itself can be opened with **Open with → Terminal** (or a double-click). If the Quick
Action is missing: log out and back in, run `killall Finder`, and check
**System Settings → Privacy & Security → Extensions → Finder**.

Uninstall:

```bash
./install-macos.sh --uninstall
```

## Files from Google Drive

Recordings may live in a folder synced by **Drive for desktop**. Before transcribing, the file must be
**downloaded locally**:

- **Windows:** in Google Drive right-click the file → **Available offline** (or **Download**). Wait
  until the cloud icon disappears. The size in Explorer must be greater than zero.
- **macOS:** in Google Drive choose **Available offline** and wait for the full download. File
  Provider files may be visible yet have no local content.

The script detects the usual placeholders: 0 B size, an open/read error, the first 8 KB all zeros, or
a cloud file attribute. It then exits with code **3** and prints the "Available offline" instruction.
It never creates or overwrites the TXT.

After transcription the TXT appears in the same Drive folder and is synced by Drive for desktop. If
the folder is read-only (or the TXT is open in another program), the write exits with code **6** and
the previous TXT stays untouched.

## Output format and write safety

- One non-empty Whisper segment = one line `[HH:MM:SS.mmm] text`.
- Time counted from the start of the given M4A, from the segment's `start` field.
- Empty segments are skipped; internal newlines are joined with a space.
- UTF-8 **without BOM**, LF line endings, trailing newline.
- Write: `<base>.txt.tmp-<pid>` in the same directory → `flush` → `fsync` → read back and compare →
  `os.replace()` onto `<base>.txt` → `fsync` the directory (POSIX). A failure before the swap removes
  only the temporary file.
- If the model returns no text, no TXT is created (code 5) — so a good earlier result is never
  replaced with an empty file.
- The M4A file is never modified.

## CLI options

```text
python whisper_transcribe.py PATH.m4a [options]

  --model NAME         tiny, base, small, medium, large-v3 or a path
                       (default large-v3)
  --language CODE      pl, en, ... or auto (default auto)
  --device DEVICE      auto, cpu, cuda (default auto)
  --compute-type TYPE  default, auto, int8, int8_float16, float16, float32
                       (default default; openai-whisper ignores it)
  --dry-run            validate the file only, no model
  --version            versions and library availability
```

Examples:

```bash
# Fast on CPU
python whisper_transcribe.py "recording — 04.12.m4a" --model small --compute-type int8

# Better quality
python whisper_transcribe.py "recording.m4a" --model medium

# Only check the path and the Drive placeholder
python whisper_transcribe.py "recording.m4a" --dry-run
```

## Exit codes

| Code | Meaning |
|---|---|
| 0 | success, `--dry-run` or `--version` |
| 2 | missing arguments, bad arguments, extension other than `.m4a` |
| 3 | file does not exist / is a directory / 0 B / placeholder or unreadable |
| 4 | no Whisper library, model load error, Python < 3.10 |
| 5 | decode/transcription error or no text |
| 6 | TXT write error (permissions, file busy, no space) |
| 130 | Ctrl+C; TXT untouched |

## Diagnostics

```bash
# What is installed?
python desktop/whisper_transcribe.py --version

# Is the file local and correctly named?
python desktop/whisper_transcribe.py "file.m4a" --dry-run

# Does Python see the libraries?
py -3 -c "import faster_whisper; print(faster_whisper.__version__)"
python3 -c "import whisper; print(whisper.__version__)"

# Does ffmpeg work?
ffmpeg -version
```

Common problems:

- **"No working Whisper library"** — install faster-whisper or openai-whisper with the same Python you
  use to run the launcher. On Windows check `py -3 -m pip show faster-whisper`.
- **"File is 0 bytes" / "all zeros"** — the recording is not downloaded from Google Drive. Set
  "Available offline" and wait.
- **Model error / no network on first run** — the model is not cached yet. Connect to the internet for
  the weight download or point `--model` at a local directory.
- **It takes long** — `small` on CPU is slower than real time; use `--compute-type int8`, close other
  heavy programs, consider `medium` only when better quality is needed.
- **Polish characters in the Windows console look like garbage** — the launcher sets `chcp 65001` and
  `PYTHONUTF8=1`. Do not remove those lines. The TXT is always UTF-8 anyway. The `.cmd` launcher
  messages are deliberately without diacritics (cmd.exe mangles syntax with UTF-8 in a batch file);
  Python messages are complete.
- **macOS asks for Terminal control** — on the first Quick Action run allow Terminal control in the
  privacy dialog. Without it transcription still runs in the background but may not open the progress
  window.
- **The TXT file is busy** — close Notepad/editor or wait for Drive to finish syncing, then rerun.

## Limitations

- No speaker diarisation and no `start --> end` ranges; the output only carries the segment start time,
  per F07.
- Quality depends on the model, microphone and language. The model can be wrong; the transcript is
  never corrected by an LLM.
- No percentage progress — only segment count and elapsed time.
- Long recordings use a lot of RAM/CPU; `large-v3` may not fit on a weaker laptop.
- On macOS the installer creates a Quick Action and a launcher; it does not create an `.app` and does
  not change the default app for `.m4a`.
- On this Windows machine **faster-whisper 1.2.1** and ffmpeg are present; **openai-whisper is not
  installed**, so the fallback path was checked syntactically only, not executed.
- **The Windows variant** has been run for real: the `.cmd` launcher with a file containing Polish
  characters, spaces and "—" (`--dry-run`), the script through `python -m py_compile`, and the
  PowerShell installer in a sandbox (copying, "Send to" shortcut, HKCU registry entry and uninstall).
  The model has not been run on a real recording.
- **The macOS variant** was checked only with `bash -n` and workflow XML validation — there is no macOS
  on this machine, so it was never executed live.

## Security

- No secrets, tokens, API keys or telemetry.
- No remote transcription services; the only network traffic is the one-off model weight download when
  they are not cached.
- The script never deletes the M4A or an earlier TXT on failure.
- The launchers never `eval` the file path; every argument is quoted.

## Model quality on Polish (2026-12-07)

The old default `small` is too weak for Polish: on the control sample "Spotkanie w sprawie garażu przy
ulicy Jana Pawła Drugiego odbędzie się w czwartek o dziesiątej" it returned "Spokini w sproju garazu
PRZY Yulicy Janapala Drużiego Odbedzi SIEW TŁORTEK ODZIŚ". The format, timestamps and UTF-8 are
correct — speech recognition is what fails.

Recommendation: `medium` (or `large-v3` on a strong CPU/GPU). On this machine without CUDA the
transcription falls back to CPU int8: an 18 s sample took 6 s with `small`. Since 2026-12-11 the
default is `large-v3` with `--language auto`; do not change those defaults without the owner's
consent, they are a deliberate time-versus-quality decision.

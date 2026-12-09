#!/bin/bash
# Instalator akcji „Transkrybuj nagranie” dla macOS.
# Wszystko instaluje się w katalogu domowym użytkownika — bez sudo.
set -euo pipefail

HERE="$(cd -- "$(dirname -- "$0")" && pwd -P)"
DEST="$HOME/Library/Scripts/Szuflada"
SERVICES="$HOME/Library/Services"
WORKFLOW_NAME="Transkrybuj nagranie.workflow"
WORKFLOW="$SERVICES/$WORKFLOW_NAME"
LAUNCHER="$DEST/Transkrybuj nagranie.command"
PY_SCRIPT="$DEST/whisper_transcribe.py"
LSREGISTER="/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister"

uninstall() {
    printf 'Usuwanie akcji „Transkrybuj nagranie”…\n'
    rm -rf "$WORKFLOW"
    rm -rf "$DEST"
    printf 'Usunięto:\n  %s\n  %s\n' "$WORKFLOW" "$DEST"
    printf 'Pliki M4A i TXT nie zostały zmienione.\n'
}

if [ "${1:-}" = "--uninstall" ]; then
    uninstall
    exit 0
fi

printf '\n=== Transkrybuj nagranie — instalacja (macOS) ===\n'

for required in "Transkrybuj nagranie.command" "whisper_transcribe.py"; do
    if [ ! -f "$HERE/$required" ]; then
        printf 'Błąd: brak pliku %s w %s\n' "$required" "$HERE" >&2
        exit 2
    fi
done

mkdir -p "$DEST" "$SERVICES"
cp -f "$HERE/whisper_transcribe.py" "$PY_SCRIPT"
cp -f "$HERE/Transkrybuj nagranie.command" "$LAUNCHER"
chmod 755 "$LAUNCHER"
chmod 644 "$PY_SCRIPT"
printf '  Zainstalowano launcher: %s\n' "$LAUNCHER"

# --- Quick Action (Automator workflow) -------------------------------------
rm -rf "$WORKFLOW"
mkdir -p "$WORKFLOW/Contents"

cat > "$WORKFLOW/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>NSServices</key>
	<array>
		<dict>
			<key>NSMenuItem</key>
			<dict>
				<key>default</key>
				<string>Transkrybuj nagranie</string>
			</dict>
			<key>NSMessage</key>
			<string>runWorkflowAsService</string>
			<key>NSRequiredContext</key>
			<dict>
				<key>NSApplicationIdentifier</key>
				<string>com.apple.finder</string>
			</dict>
			<key>NSSendFileTypes</key>
			<array>
				<string>public.mpeg-4-audio</string>
				<string>com.apple.m4a-audio</string>
			</array>
		</dict>
	</array>
</dict>
</plist>
PLIST

cat > "$WORKFLOW/Contents/document.wflow" <<'WFLOW'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>AMApplicationBuild</key>
	<string>509.1</string>
	<key>AMApplicationVersion</key>
	<string>2.10</string>
	<key>AMDocumentVersion</key>
	<string>2</string>
	<key>actions</key>
	<array>
		<dict>
			<key>action</key>
			<dict>
				<key>AMAccepts</key>
				<dict>
					<key>Container</key>
					<string>List</string>
					<key>Optional</key>
					<true/>
					<key>Types</key>
					<array>
						<string>com.apple.cocoa.string</string>
					</array>
				</dict>
				<key>AMActionVersion</key>
				<string>2.0.3</string>
				<key>AMApplication</key>
				<array>
					<string>Automator</string>
				</array>
				<key>AMParameterProperties</key>
				<dict>
					<key>COMMAND_STRING</key>
					<dict/>
					<key>CheckedForUserDefaultShell</key>
					<dict/>
					<key>inputMethod</key>
					<dict/>
					<key>shell</key>
					<dict/>
					<key>source</key>
					<dict/>
				</dict>
				<key>AMProvides</key>
				<dict>
					<key>Container</key>
					<string>List</string>
					<key>Types</key>
					<array>
						<string>com.apple.cocoa.string</string>
					</array>
				</dict>
				<key>ActionBundlePath</key>
				<string>/System/Library/Automator/Run Shell Script.action</string>
				<key>ActionName</key>
				<string>Run Shell Script</string>
				<key>ActionParameters</key>
				<dict>
					<key>COMMAND_STRING</key>
					<string>"$HOME/Library/Scripts/Szuflada/Transkrybuj nagranie.command" "$@"</string>
					<key>CheckedForUserDefaultShell</key>
					<true/>
					<key>inputMethod</key>
					<integer>1</integer>
					<key>shell</key>
					<string>/bin/bash</string>
					<key>source</key>
					<string></string>
				</dict>
				<key>BundleIdentifier</key>
				<string>com.apple.RunShellScript</string>
				<key>CFBundleVersion</key>
				<string>2.0.3</string>
				<key>CanShowSelectedItemsWhenRun</key>
				<false/>
				<key>CanShowWhenRun</key>
				<true/>
				<key>Category</key>
				<array>
					<string>AMCategoryUtilities</string>
				</array>
				<key>Class Name</key>
				<string>RunShellScriptAction</string>
				<key>InputUUID</key>
				<string>9E0B2E8A-6A5B-4E4F-9A1C-3D8A5C1F7B21</string>
				<key>Keywords</key>
				<array>
					<string>Shell</string>
					<string>Script</string>
					<string>Command</string>
					<string>Run</string>
					<string>Unix</string>
				</array>
				<key>OutputUUID</key>
				<string>4F6D1C2B-8E3A-4B7D-9C5E-2A1F0D8B6C34</string>
				<key>UUID</key>
				<string>7A3C9D10-5B2E-4F68-8A1D-6C4B2E9F0A57</string>
				<key>UnlocalizedApplications</key>
				<array>
					<string>Automator</string>
				</array>
				<key>arguments</key>
				<dict>
					<key>0</key>
					<dict>
						<key>default value</key>
						<integer>1</integer>
						<key>name</key>
						<string>inputMethod</string>
						<key>required</key>
						<string>0</string>
						<key>type</key>
						<string>0</string>
						<key>uuid</key>
						<string>0</string>
					</dict>
					<key>1</key>
					<dict>
						<key>default value</key>
						<true/>
						<key>name</key>
						<string>CheckedForUserDefaultShell</string>
						<key>required</key>
						<string>0</string>
						<key>type</key>
						<string>0</string>
						<key>uuid</key>
						<string>1</string>
					</dict>
					<key>2</key>
					<dict>
						<key>default value</key>
						<string></string>
						<key>name</key>
						<string>source</string>
						<key>required</key>
						<string>0</string>
						<key>type</key>
						<string>0</string>
						<key>uuid</key>
						<string>2</string>
					</dict>
					<key>3</key>
					<dict>
						<key>default value</key>
						<string></string>
						<key>name</key>
						<string>COMMAND_STRING</string>
						<key>required</key>
						<string>0</string>
						<key>type</key>
						<string>0</string>
						<key>uuid</key>
						<string>3</string>
					</dict>
					<key>4</key>
					<dict>
						<key>default value</key>
						<string>/bin/bash</string>
						<key>name</key>
						<string>shell</string>
						<key>required</key>
						<string>0</string>
						<key>type</key>
						<string>0</string>
						<key>uuid</key>
						<string>4</string>
					</dict>
				</dict>
				<key>isViewVisible</key>
				<integer>1</integer>
				<key>location</key>
				<string>309.000000:305.000000</string>
				<key>nibPath</key>
				<string>/System/Library/Automator/Run Shell Script.action/Contents/Resources/Base.lproj/main.nib</string>
			</dict>
			<key>isViewVisible</key>
			<integer>1</integer>
		</dict>
	</array>
	<key>connectors</key>
	<dict/>
	<key>workflowMetaData</key>
	<dict>
		<key>applicationBundleID</key>
		<string>com.apple.finder</string>
		<key>applicationBundleIDsByPath</key>
		<dict>
			<key>/System/Library/CoreServices/Finder.app</key>
			<string>com.apple.finder</string>
		</dict>
		<key>applicationPath</key>
		<string>/System/Library/CoreServices/Finder.app</string>
		<key>applicationPaths</key>
		<array>
			<string>/System/Library/CoreServices/Finder.app</string>
		</array>
		<key>inputTypeIdentifier</key>
		<string>com.apple.Automator.fileSystemObject</string>
		<key>outputTypeIdentifier</key>
		<string>com.apple.Automator.nothing</string>
		<key>presentationMode</key>
		<integer>15</integer>
		<key>processesInput</key>
		<integer>0</integer>
		<key>serviceApplicationBundleID</key>
		<string>com.apple.finder</string>
		<key>serviceApplicationPath</key>
		<string>/System/Library/CoreServices/Finder.app</string>
		<key>serviceInputTypeIdentifier</key>
		<string>com.apple.Automator.fileSystemObject</string>
		<key>serviceOutputTypeIdentifier</key>
		<string>com.apple.Automator.nothing</string>
		<key>serviceProcessesInput</key>
		<integer>0</integer>
		<key>systemImageName</key>
		<string>NSActionTemplate</string>
		<key>useAutomaticInputType</key>
		<integer>0</integer>
		<key>workflowTypeIdentifier</key>
		<string>com.apple.Automator.servicesMenu</string>
	</dict>
</dict>
</plist>
WFLOW

chmod 755 "$WORKFLOW" "$WORKFLOW/Contents"
chmod 644 "$WORKFLOW/Contents/Info.plist" "$WORKFLOW/Contents/document.wflow"
printf '  Zainstalowano Quick Action: %s\n' "$WORKFLOW"

if command -v plutil >/dev/null 2>&1; then
    plutil -lint "$WORKFLOW/Contents/Info.plist" >/dev/null
    plutil -lint "$WORKFLOW/Contents/document.wflow" >/dev/null
    printf '  Poprawność plist: OK\n'
fi

if [ -x "$LSREGISTER" ]; then
    "$LSREGISTER" -f "$WORKFLOW" >/dev/null 2>&1 || true
fi

printf '\n=== Jak używać ===\n'
printf '1. W Finderze zaznacz plik .m4a (można kilka).\n'
printf '2. Kliknij prawym przyciskiem → „Szybkie akcje” → „Transkrybuj nagranie”.\n'
printf '3. Otworzy się Terminal z postępem; powstanie <nazwa>.txt obok nagrania.\n\n'
printf 'Można też dwukliknąć launcher (bez wybranego pliku pokaże okno wyboru):\n'
printf '  %s\n\n' "$LAUNCHER"
printf '=== Otwórz za pomocą ===\n'
printf 'Quick Action jest przypisana do plików audio MPEG-4 i pojawia się w menu\n'
printf '„Szybkie akcje”. macOS zwykle nie pokazuje pliku .command na liście\n'
printf 'aplikacji w „Otwórz za pomocą”, dlatego do otwierania M4A używaj Quick Action.\n'
printf 'Jeśli chcesz uruchomić sam launcher: kliknij .command prawym przyciskiem\n'
printf '→ „Otwórz za pomocą” → Terminal (albo po prostu dwuklik).\n\n'
printf 'Jeśli akcja nie jest widoczna: wyloguj się i zaloguj ponownie albo\n'
printf 'uruchom „killall Finder”. Sprawdź też\n'
printf 'System Settings → Privacy & Security → Extensions → Finder.\n\n'

if command -v python3 >/dev/null 2>&1; then
    printf 'Wykryty Python: %s\n' "$(command -v python3)"
    python3 --version 2>&1 || true
else
    printf 'UWAGA: nie znaleziono python3 w PATH.\n'
fi
if ! command -v ffmpeg >/dev/null 2>&1; then
    printf 'UWAGA: nie znaleziono ffmpeg w PATH (wymagany przez openai-whisper).\n'
fi

printf '\nWymagania:\n'
printf '  python3 -m pip install --user faster-whisper\n'
printf '  lub\n'
printf '  python3 -m pip install --user openai-whisper\n'
printf '  brew install ffmpeg   # jeśli brak ffmpeg\n'
printf 'Model (domyślnie small) pobierze się przy pierwszym uruchomieniu.\n'
printf 'Pliki z Dysku Google muszą być pobrane lokalnie („Dostępne offline”).\n'
printf '\nDeinstalacja: %s --uninstall\n\n' "$0"

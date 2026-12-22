package pl.teczar.szuflada.call;

import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Recorder daemon for phone calls.
 *
 * Runs outside the app process, started from an ADB shell (uid 2000), because only that uid may read
 * the call stream (VOICE_CALL). Plain Java on purpose: it is launched with
 * {@code CLASSPATH=<apk> app_process /system/bin pl.teczar.szuflada.call.CallDaemon <base>}, and a
 * plain class with no Kotlin library behind it is what survives that launch.
 *
 * Writes raw PCM ({@code <base>.pcm}) and wraps it into a WAV ({@code <base>.wav}) on a clean stop.
 * A kill loses the header but never the audio, so the file can be wrapped later with ffmpeg:
 * {@code ffmpeg -f s16le -ar 16000 -ac 1 -i <base>.pcm <base>.wav}.
 *
 * Stop gently by creating {@code <base>.stop}; SIGTERM also finishes the file.
 */
public final class CallDaemon {

    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNELS = 1;

    /**
     * Nagrywanie rozmów z komunikatorów (WhatsApp i podobne) — wyłączone 13.12.2026.
     *
     * Android 12 nie udostępnia dźwięku rozmowy VoIP: `VOICE_CALL` i `REMOTE_SUBMIX` dają czyste
     * zera, a mikrofon łapie tylko pokój. W pliku zostawał sygnał połączenia i szum, więc wpis
     * w bibliotece obiecywał rozmowę, której w nim nie było. Pomiar i źródła:
     * docs/research/voip-call-capture.md.
     *
     * Włączyć, gdy telefon dostanie Androida 14+ (albo roota): powłoka ma wtedy
     * `CAPTURE_VOICE_COMMUNICATION_OUTPUT` i trzeba dodać miks `AudioPolicy` z dźwiękiem
     * rozmowy, zmieszany z mikrofonem.
     */
    private static final boolean VOIP_CAPTURE = false;
    private static final int BITS = 16;

    private static volatile boolean running = true;

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("USAGE: CallDaemon <session-directory> [call|mic]");
            System.exit(2);
        }
        // Tryb diagnostyczny: otwiera kilka źródeł nagrywania naraz i mówi, w którym faktycznie
        // jest rozmowa. Potrzebny, bo przy rozmowie WhatsApp nagranie z mikrofonu zawierało tylko
        // sygnał połączenia, a system wycisza mikrofon aplikacjom postronnym (13.12).
        if (args.length >= 3 && "probe".equals(args[1])) {
            probe(args[0], Integer.parseInt(args[2]), args.length > 3 ? Integer.parseInt(args[3]) : 15);
            return;
        }
        // Sesja = katalog; nazwy plików są stałe, bo aplikacja czyta je bez zgadywania.
        // Shell nie wejdzie do prywatnego katalogu aplikacji, więc to leży na pamięci współdzielonej.
        final File sessionDir = new File(args[0]);
        //noinspection ResultOfMethodCallIgnored
        sessionDir.mkdirs();
        final String base = new File(sessionDir, "audio").getPath();
        final boolean forceMic = args.length > 1 && "mic".equalsIgnoreCase(args[1]);
        // Tryb długożyjący (#22): `sessionDir` jest katalogiem sterującym (tu żyje log i znacznik
        // stopu), a każda rozmowa dostaje własny katalog sesji obok — `calls/live_<czas>`.
        // Bez tego jeden dzień nagrywania byłby jednym plikiem z dziurami między rozmowami.
        final boolean live = args.length > 1 && "live".equalsIgnoreCase(args[1]);
        final File liveRoot = live ? sessionDir.getParentFile() : null;
        final File stop = new File(sessionDir, "audio.stop");
        if (stop.exists()) {
            //noinspection ResultOfMethodCallIgnored
            stop.delete();
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> running = false, "shutdown"));
        System.out.println("UID my=" + android.os.Process.myUid()
                + " euid=" + android.os.Process.myTid()
                + " pkg=" + CallDaemon.class.getPackage());

        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) {
            System.out.println("ERROR minBufferSize=" + minBuf);
            System.exit(3);
        }
        int bufSize = Math.max(minBuf * 2, SAMPLE_RATE);   // at least ~0.5 s per read

        AudioRecord record = null;
        IOException lastError = null;
        // Które źródło faktycznie działa — tryb długożyjący zapisuje je do logu każdej rozmowy.
        int sourceUsed = 0;
        int[] sources = forceMic
                ? new int[]{MediaRecorder.AudioSource.MIC}
                : new int[]{
                        MediaRecorder.AudioSource.VOICE_CALL,
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        MediaRecorder.AudioSource.MIC,
                };
        for (int source : sources) {
            try {
                AudioRecord candidate = buildRecorder(source, bufSize);
                if (candidate != null && candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                    record = candidate;
                    sourceUsed = source;
                    System.out.println("SOURCE " + source + " rate=" + SAMPLE_RATE + " ch=" + CHANNELS);
                    break;
                }
                if (candidate != null) candidate.release();
            } catch (Throwable t) {
                lastError = new IOException("source " + source + ": " + t);
                System.out.println("SOURCE_FAIL " + source + " " + t);
            }
        }
        if (record == null) {
            System.out.println("ERROR no usable source " + (lastError == null ? "" : lastError.getMessage()));
            System.exit(4);
        }

        long startedAt = System.currentTimeMillis();
        long firstAudioAt = 0L;
        // Rozmowa VoIP nie przechodzi przez `VOICE_CALL`, więc obok nagrywamy mikrofon — ale tylko
        // wtedy, gdy inna aplikacja faktycznie go trzyma. Inaczej mikrofon byłby otwarty bez powodu.
        Object audioManager = null;
        try {
            android.content.Context ctx = shellCtxCached();
            audioManager = ctx == null ? null : ctx.getSystemService(android.content.Context.AUDIO_SERVICE);
        } catch (Throwable ignored) {
        }
        VoipCapture voip = live ? null : new VoipCapture(base + ".voip.pcm", bufSize, audioManager);
        if (voip != null) voip.start();
        long bytes = 0;
        int peak = 0;
        byte[] buf = new byte[bufSize];
        String pcmPath = base + ".pcm";
        OutputStream out = null;
        // Widoczna także po wyjściu z `try`, żeby domknąć ostatnią granicę rozmowy.
        boolean callActive = false;
        long callEndedAt = 0L;
        try {
            record.startRecording();
            System.out.println("READY " + pcmPath + " state=" + record.getState()
                    + " rec=" + record.getRecordingState() + " minBuf=" + minBuf
                    + " bufFrames=" + record.getBufferSizeInFrames()
                    + (record.getActiveRecordingConfiguration() != null
                        ? " silenced=" + record.getActiveRecordingConfiguration().isClientSilenced() : ""));
            OtherRecorder probe = otherCallRecorder();
            System.out.println("VOIP other=" + (probe.holder == null
                    ? (probe.dumpFailed ? "dump-failed" : "none") : probe.holder.toString()));
            System.out.println("VOIP micConcurrent=" + probeConcurrentMic(bufSize));
            long nextTick = System.currentTimeMillis() + 5000;
            int reads = 0;
            // Auto-stop: dopiero po usłyszanej rozmowie cisza oznacza jej koniec. Bez flagi
            // „widziałem dźwięk” uzbrojenie na cały dzień zamknęłoby się w pierwszej minucie.
            boolean sawAudio = false;
            int windowPeak = 0;
            long silentSince = 0L;
            while (running && !stop.exists()) {
                int read;
                try {
                    read = record.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
                } catch (Throwable t) {
                    // Źródło padło (system odebrał AudioRecord) — w trybie długożyjącym to nie
                    // może kończyć całego uzbrojenia (#22).
                    System.out.println("READ_THROW " + t);
                    read = -1000;
                }
                if (reads < 3) {
                    System.out.println("READ#" + reads + " => " + read);
                    reads++;
                }
                if (read < 0) {
                    System.out.println("READ_ERROR " + read);
                    if (!live) break;
                    AudioRecord again = reopenRecorder(record, sources, bufSize, sourceUsed);
                    if (again == null) {
                        System.out.println("READ_REOPEN failed at=" + now());
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException ie) {
                            break;
                        }
                        continue;
                    }
                    record = again;
                    try {
                        record.startRecording();
                    } catch (Throwable t) {
                        System.out.println("READ_REOPEN start failed " + t);
                    }
                    System.out.println("READ_REOPENED state=" + record.getState() + " at=" + now());
                    continue;
                }
                int bufPeak = 0;
                if (read > 0) {
                    for (int i = 0; i + 1 < read; i += 2) {
                        int v = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                        int a = Math.abs(v);
                        if (a > peak) peak = a;
                        if (a > windowPeak) windowPeak = a;
                        if (a > bufPeak) bufPeak = a;
                    }
                }
                // Granica rozmowy liczona PRZED zapisem tej porcji: znacznik musi wskazywać
                // pierwszy bajt rozmowy. Wcześniej tryb czytano po zapisie i pół sekundy
                // dźwięku wypadało z każdego cięcia (13.12, przegląd).
                // Pytamy o tryb także wtedy, gdy nie ma danych: po rozłączeniu strumień potrafi
                // milczeć, a rozmowa jest już skończona — bez tego domena czekałaby na następną.
                int modeNow = audioMode(audioManager);
                boolean inCallNow = modeNow == 2;
                if (inCallNow && !callActive) {
                    callActive = true;
                    long segAt = System.currentTimeMillis();
                    System.out.println("CALL SEG_OPEN bytes=" + bytes + " at=" + segAt);
                    if (live) {
                        // Tryb długożyjący (#22): każda rozmowa to osobny katalog sesji.
                        if (liveBegin(liveRoot, segAt, sourceUsed)) pcmPath = liveCall.pcm;
                        bytes = 0L;
                        peak = 0;
                        startedAt = segAt;
                        firstAudioAt = 0L;
                    }
                } else if (!inCallNow && callActive) {
                    callActive = false;
                    callEndedAt = System.currentTimeMillis();
                    System.out.println("CALL SEG_CLOSE bytes=" + bytes + " at=" + callEndedAt);
                    if (live) {
                        if (out != null) {
                            try {
                                out.close();
                            } catch (IOException ignored) {
                            }
                            out = null;
                        }
                        liveFinish(callEndedAt, bytes, peak, startedAt);
                        bytes = 0L;
                        peak = 0;
                    }
                }
                if (read == 0) {
                    // VOICE_CALL delivers nothing while there is no call; sleep instead of spinning.
                    try {
                        Thread.sleep(live ? 40 : 20);
                    } catch (InterruptedException ie) {
                        break;
                    }
                } else {
                    // Plik powstaje przy pierwszym dźwięku. Uzbrojenie na cały dzień nie może
                    // zapisywać godzin ciszy (96 kB/s = 8 GB na dobę) ani zaczynać się od zera:
                    // nagranie ma zaczynać się tam, gdzie zaczyna się rozmowa.
                    // W trybie długożyjącym piszemy tylko w trakcie rozmowy — między rozmowami
                    // strumień bywa niezerowy i bez tego plik rósłby przez całą dobę.
                    boolean recordNow = !live || (callActive && liveCall != null);
                    if (recordNow && out == null && bufPeak >= CallSilenceRule.PEAK_THRESHOLD) {
                        // Dopisujemy z tego samego powodu co przy VoIP: ponowne otwarcie po
                        // utracie źródła nie może skasować tego, co już nagrane.
                        out = new FileOutputStream(pcmPath, true);
                        firstAudioAt = System.currentTimeMillis() - (read / (SAMPLE_RATE * 2L)) * 1000L;
                        startedAt = firstAudioAt;
                        System.out.println("AUDIO_START bufPeak=" + bufPeak + " at=" + now());
                    }
                    if (out != null) {
                        out.write(buf, 0, read);
                        bytes += read;
                    }
                }
                if (System.currentTimeMillis() >= nextTick) {
                    if (out != null) out.flush();
                    System.out.println("TICK bytes=" + bytes + " ms=" + (bytes / (SAMPLE_RATE * 2L) * 1000L)
                            + " peak=" + peak + " window=" + windowPeak + " at=" + now()
                            + (live ? " live=" + (callActive ? "call" : "idle") : ""));
                    long nowMs = System.currentTimeMillis();
                    if (!live) {
                        OtherRecorder others = otherCallRecorder();
                        if (others.holder != null) System.out.println("VOIP other=" + others.holder);
                        if (windowPeak >= CallSilenceRule.PEAK_THRESHOLD) {
                            sawAudio = true;
                            silentSince = 0L;
                        } else if (sawAudio && silentSince == 0L) {
                            silentSince = nowMs;
                        }
                        windowPeak = 0;
                        // Rozmowa telefoniczna w tym samym nagraniu ma pierwszeństwo: zniknięcie
                        // WhatsAppa nie może uciąć GSM-u, który właśnie się zaczął (13.12, przegląd).
                        boolean voipOver = voip.sawCall && voip.goneForMs() > 15_000L && !callActive;
                        if (voipOver) {
                            // Cisza nie zadziała przy mikrofonie: szum pokoju nie milknie. Końcem
                            // rozmowy VoIP jest moment, w którym druga aplikacja puszcza mikrofon.
                            System.out.println("AUTO_STOP reason=voip goneMs=" + voip.goneForMs()
                                    + " voipBytes=" + voip.bytes + " at=" + now());
                            new FileOutputStream(stop).close();
                            break;
                        }
                        if (CallSilenceRule.isCallOver(sawAudio, silentSince == 0L ? 0L : nowMs - silentSince)) {
                            System.out.println("AUTO_STOP silenceMs=" + (nowMs - silentSince) + " at=" + now());
                            new FileOutputStream(stop).close();
                            break;
                        }
                        // Rozmowa telefoniczna jest skończona, gdy system wychodzi z trybu rozmowy.
                        // Czekanie na ciszę trzymało nagranie i pasek nagrywania jeszcze 27 s po
                        // rozłączeniu, a do pliku trafiał ogon ciszy (13.12, zgłoszenie właściciela).
                        if (!callActive && callEndedAt > 0L && nowMs - callEndedAt > 5_000L) {
                            System.out.println("AUTO_STOP reason=call endedMs=" + (nowMs - callEndedAt)
                                    + " at=" + now());
                            new FileOutputStream(stop).close();
                            break;
                        }
                    } else {
                        // Tryb długożyjący nie kończy się sam — trwa do wyłączenia albo restartu.
                        windowPeak = 0;
                    }
                    nextTick = nowMs + 5000;
                }
            }
            record.stop();
        } catch (IOException e) {
            System.out.println("IO_ERROR " + e);
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            record.release();
        }

        if (voip != null) voip.stopAndClose();
        if (callActive) {
            long segAt = System.currentTimeMillis();
            System.out.println("CALL SEG_CLOSE bytes=" + bytes + " at=" + segAt);
            if (live) {
                // Uzbrojenie wyłączone w trakcie rozmowy: jej plik i tak musi być domknięty.
                liveFinish(segAt, bytes, peak, startedAt);
            }
        }
        if (live) {
            System.out.println("DONE live at=" + now());
            // Ostatni broadcast gasi powiadomienie i znacznik uzbrojenia w aplikacji.
            broadcast("pl.teczar.szuflada.CALL_ENDED");
            // Proces nie ma czego pilnować — sesja zamknięta, znacznik stopu obejrzany.
            System.exit(0);
        }
        long endedAt = System.currentTimeMillis();
        int written = new File(pcmPath).isFile() ? wrapWav(pcmPath, base + ".wav") : 0;
        // Rozmowa WhatsApp nie uruchamia ścieżki telefonicznej, więc `startedAt` zostawał czasem
        // uzbrojenia (np. 10:05 przy rozmowie o 10:16). Wpis w bibliotece ma wtedy złą godzinę.
        long entryStartAt = startedAt;
        if (bytes == 0L && voip.firstAt > 0L) entryStartAt = voip.firstAt;
        writeSidecar(base + ".json", entryStartAt, endedAt, bytes, peak, written, voip.bytes, voip.peak);
        System.out.println("DONE bytes=" + bytes + " wav=" + written + " voipBytes=" + voip.bytes
                + " voipPeak=" + voip.peak + " wall_ms=" + (endedAt - startedAt));
        // Powiadomienie żyje w SystemUI i przeżyje ten proces. Broadcast budzi aplikację, która je gasi
        // — inaczej po auto-stopie pasek dalej twierdzi, że trwa nagrywanie.
        broadcast("pl.teczar.szuflada.CALL_ENDED");
        // Sesja zamknięta — proces nie ma czego pilnować. Żywy proces trzymał ikonę nagrywania
        // na pasku statusu długo po rozmowie (13.12, zgłoszenie właściciela).
        System.exit(0);
    }

    /** Stan rozmowy trybu długożyjącego (null między rozmowami). */
    private static LiveCall liveCall;

    private static final class LiveCall {
        File dir;
        String pcm;
        String wav;
        String json;
        long startedAt;
    }

    /**
     * Otwiera katalog nowej rozmowy w trybie długożyjącym (#22): `calls/live_<czas>`.
     * `audio.active` znaczy „demon jeszcze tu pisze” — importer takich katalogów nie rusza,
     * dopóki nie zobaczy `audio.done` po stronie importera.
     */
    private static boolean liveBegin(File root, long atMs, int source) {
        try {
            String name = "live_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(atMs));
            File dir = new File(root, name);
            int n = 1;
            while (dir.exists() && n < 100) {
                dir = new File(root, name + "_" + (++n));
            }
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            LiveCall c = new LiveCall();
            c.dir = dir;
            c.pcm = new File(dir, "audio.pcm").getPath();
            c.wav = new File(dir, "audio.wav").getPath();
            c.json = new File(dir, "audio.json").getPath();
            c.startedAt = atMs;
            new FileOutputStream(new File(dir, "audio.active")).close();
            append(new File(dir, "daemon.log"), "SOURCE " + source + " rate=" + SAMPLE_RATE + " ch=" + CHANNELS);
            append(new File(dir, "daemon.log"), "CALL SEG_OPEN bytes=0 at=" + atMs);
            liveCall = c;
            System.out.println("LIVE SEG_OPEN dir=" + dir.getName() + " at=" + now());
            return true;
        } catch (Throwable t) {
            System.out.println("LIVE SEG_OPEN failed " + t);
            liveCall = null;
            return false;
        }
    }

    /**
     * Domknięcie jednej rozmowy w trybie długożyjącym: WAV, sidecar, `audio.done` i broadcast
     * do importera. Demon żyje dalej i czeka na następną rozmowę.
     */
    private static void liveFinish(long atMs, long bytes, int peak, long startedAt) {
        LiveCall c = liveCall;
        if (c == null) return;
        liveCall = null;
        int written = new File(c.pcm).isFile() ? wrapWav(c.pcm, c.wav) : 0;
        append(new File(c.dir, "daemon.log"), "CALL SEG_CLOSE bytes=" + bytes + " at=" + atMs);
        writeSidecar(c.json, startedAt > 0L ? startedAt : c.startedAt, atMs, bytes, peak, written, 0L, 0);
        //noinspection ResultOfMethodCallIgnored
        new File(c.dir, "audio.active").delete();
        try {
            new FileOutputStream(new File(c.dir, "audio.done")).close();
        } catch (IOException ignored) {
        }
        System.out.println("LIVE SEG_CLOSE dir=" + c.dir.getName() + " bytes=" + bytes + " wav=" + written
                + " at=" + now());
        // Odbiornik w aplikacji wciąga tę sesję do biblioteki — bez otwierania Szuflady.
        broadcast("pl.teczar.szuflada.CALL_SEGMENT_DONE");
    }

    /** Dopisuje linię do logu sesji (tryb długożyjący ma osobny log na każdą rozmowę). */
    private static void append(File file, String line) {
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write((line + "\n").getBytes("UTF-8"));
        } catch (IOException e) {
            System.out.println("LIVE_LOG_ERROR " + e);
        }
    }

    /** Budzi odbiornik aplikacji (powłoka jest innym uid, więc tylko przez `am broadcast`). */
    private static void broadcast(String action) {
        try {
            Runtime.getRuntime().exec(new String[]{"sh", "-c",
                    "am broadcast -n pl.teczar.szuflada/.call.CallEndedReceiver "
                            + "-a " + action + " --user 0 >/dev/null 2>&1"}).waitFor();
            System.out.println("BROADCAST " + action + " at=" + now());
        } catch (Throwable t) {
            System.out.println("BROADCAST failed " + action + " " + t);
        }
    }

    /**
     * #22: po błędzie odczytu otwiera źródło na nowo, zamiast kończyć całe uzbrojenie.
     * Najpierw to samo źródło, które działało, potem reszta w dotychczasowej kolejności.
     */
    private static AudioRecord reopenRecorder(AudioRecord broken, int[] sources, int bufSize, int preferred) {
        if (broken != null) {
            try {
                broken.stop();
            } catch (Throwable ignored) {
            }
            try {
                broken.release();
            } catch (Throwable ignored) {
            }
        }
        java.util.List<Integer> order = new java.util.ArrayList<>();
        if (preferred > 0) order.add(preferred);
        for (int s : sources) {
            if (s != preferred) order.add(s);
        }
        for (int source : order) {
            try {
                AudioRecord candidate = buildRecorder(source, bufSize);
                if (candidate != null && candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                    System.out.println("READ_REOPEN source=" + source);
                    return candidate;
                }
                if (candidate != null) candidate.release();
            } catch (Throwable t) {
                System.out.println("READ_REOPEN fail source=" + source + " " + t);
            }
        }
        return null;
    }

    /** Build a recorder with a shell-attributed context; without it Android 12 delivers silence. */
    /**
     * Nagrywa jednym źródłem przez kilka sekund i raportuje poziom — diagnoza, które źródło
     * w ogóle przenosi rozmowę WhatsApp. Źródła nie otwieramy równolegle, bo system pozwala
     * tylko jednej aplikacji na mikrofon; chodzi o to, by zmierzyć każde osobno w tej samej rozmowie.
     */
    private static void probe(String dirPath, int source, int seconds) {
        File dir = new File(dirPath);
        dir.mkdirs();
        File outFile = new File(dir, "probe_" + source + ".pcm");
        AudioRecord rec = null;
        FileOutputStream out = null;
        long peak = 0L;
        long sumSq = 0L;
        long samples = 0L;
        int silentSec = 0;
        try {
            rec = buildRecorder(source, 3840 * 4);
            System.out.println("PROBE source=" + source + " state=" + rec.getState());
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return;
            out = new FileOutputStream(outFile);
            rec.startRecording();
            byte[] buf = new byte[9600];
            long end = System.currentTimeMillis() + seconds * 1000L;
            long secEnd = System.currentTimeMillis() + 1000L;
            long secPeak = 0L;
            long secBytes = 0L;
            while (System.currentTimeMillis() < end) {
                int read = rec.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
                if (read <= 0) continue;
                out.write(buf, 0, read);
                secBytes += read;
                for (int i = 0; i + 1 < read; i += 2) {
                    short v = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                    int a = Math.abs(v);
                    if (a > peak) peak = a;
                    if (a > secPeak) secPeak = a;
                    sumSq += (long) v * v;
                    samples++;
                }
                if (System.currentTimeMillis() >= secEnd) {
                    System.out.println("PROBE sec src=" + source + " peakSec=" + secPeak + " bytes=" + secBytes);
                    if (secPeak < 200) silentSec++;
                    secPeak = 0L;
                    secBytes = 0L;
                    secEnd += 1000L;
                }
            }
            double rms = samples > 0 ? Math.sqrt((double) sumSq / samples) : 0;
            System.out.println("PROBE DONE source=" + source + " bytes=" + outFile.length()
                    + " peak=" + peak + " rms=" + Math.round(rms) + " silentSec=" + silentSec);
        } catch (Throwable t) {
            System.out.println("PROBE error source=" + source + " " + t);
        } finally {
            if (rec != null) {
                try {
                    rec.stop();
                } catch (Throwable ignored) {
                }
                try {
                    rec.release();
                } catch (Throwable ignored) {
                }
            }
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static AudioRecord buildRecorder(int source, int bufSize) throws Exception {
        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build();
        AudioRecord.Builder builder = new AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufSize);
        Context ctx = systemContext();
        if (ctx != null) {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                builder.setContext(ctx);
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 30 && isPrivacySwitchable(source)) {
            try {
                builder.setPrivacySensitive(false);
            } catch (Throwable ignored) {
            }
        }
        return builder.build();
    }

    /**
     * Only the sources that are not "private capture" accept an explicit privacy flag; setting it on
     * VOICE_CALL makes AudioRecord throw "Cannot request private capture with source".
     */
    private static boolean isPrivacySwitchable(int source) {
        return source == MediaRecorder.AudioSource.MIC
                || source == MediaRecorder.AudioSource.CAMCORDER
                || source == MediaRecorder.AudioSource.VOICE_RECOGNITION
                || source == MediaRecorder.AudioSource.VOICE_COMMUNICATION
                || source == MediaRecorder.AudioSource.UNPROCESSED;
    }

    private static Context cachedCtx;

    /** Ten sam kontekst powłoki dla wszystkich wątków — budowanie go kosztuje i loguje. */
    private static Context shellCtxCached() {
        if (cachedCtx == null) cachedCtx = systemContext();
        return cachedCtx;
    }

    private static Context systemContext() {
        try {
            try {
                android.os.Looper.prepareMainLooper();
            } catch (Throwable ignored) {
            }
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object thread = null;
            try {
                java.lang.reflect.Method current = activityThread.getDeclaredMethod("currentActivityThread");
                thread = current.invoke(null);
            } catch (Throwable ignored) {
            }
            if (thread == null) {
                java.lang.reflect.Method systemMain = activityThread.getDeclaredMethod("systemMain");
                thread = systemMain.invoke(null);
            }
            if (thread == null) {
                System.out.println("CTX_FAIL no ActivityThread");
                return null;
            }
            java.lang.reflect.Method getSystemContext = activityThread.getDeclaredMethod("getSystemContext");
            Context base = (Context) getSystemContext.invoke(thread);
            System.out.println("CTX ok base=" + (base == null ? "null" : base.getPackageName()));
            return base == null ? null : new ShellContext(base);
        } catch (Throwable t) {
            Throwable cause = t.getCause() == null ? t : t.getCause();
            System.out.println("CTX_FAIL " + t + " cause=" + cause);
            return null;
        }
    }

    /** Reports itself as com.android.shell so the attribution matches uid 2000. */
    private static final class ShellContext extends ContextWrapper {
        ShellContext(Context base) {
            super(base);
            forceAttribution(base);
        }

        /**
         * ContextImpl builds its AttributionSource from the package it was created with ("android",
         * uid 1000 here). AudioRecord on Android 12 checks that source, so it is replaced with the
         * real one: com.android.shell, uid 2000.
         */
        private static void forceAttribution(Context base) {
            try {
                Class<?> attribution = Class.forName("android.content.AttributionSource");
                Object source;
                try {
                    java.lang.reflect.Constructor<?> ctor =
                            attribution.getDeclaredConstructor(int.class, String.class, String.class);
                    ctor.setAccessible(true);
                    source = ctor.newInstance(android.os.Process.myUid(), "com.android.shell", (String) null);
                } catch (Throwable noCtor) {
                    Class<?> builderClass = Class.forName("android.content.AttributionSource$Builder");
                    java.lang.reflect.Constructor<?> bctor = builderClass.getDeclaredConstructor(int.class);
                    bctor.setAccessible(true);
                    Object builder = bctor.newInstance(android.os.Process.myUid());
                    java.lang.reflect.Method setPkg = builderClass.getDeclaredMethod("setPackageName", String.class);
                    setPkg.setAccessible(true);
                    Object built = setPkg.invoke(builder, "com.android.shell");
                    java.lang.reflect.Method build = builderClass.getDeclaredMethod("build");
                    build.setAccessible(true);
                    source = build.invoke(built);
                }
                Class<?> c = base.getClass();
                while (c != null) {
                    try {
                        java.lang.reflect.Field f = c.getDeclaredField("mAttributionSource");
                        f.setAccessible(true);
                        f.set(base, source);
                        System.out.println("CTX attribution=" + source);
                        return;
                    } catch (NoSuchFieldException next) {
                        c = c.getSuperclass();
                    }
                }
                System.out.println("CTX attribution field not found");
            } catch (Throwable t) {
                System.out.println("CTX attribution failed: " + t);
            }
        }

        @Override
        public int checkPermission(String permission, int pid, int uid) {
            if (isCapturePermission(permission)) return android.content.pm.PackageManager.PERMISSION_GRANTED;
            return super.checkPermission(permission, pid, uid);
        }

        @Override
        public int checkCallingOrSelfPermission(String permission) {
            if (isCapturePermission(permission)) return android.content.pm.PackageManager.PERMISSION_GRANTED;
            return super.checkCallingOrSelfPermission(permission);
        }

        @Override
        public int checkSelfPermission(String permission) {
            if (isCapturePermission(permission)) return android.content.pm.PackageManager.PERMISSION_GRANTED;
            return super.checkSelfPermission(permission);
        }

        @Override
        public void enforcePermission(String permission, int pid, int uid, String message) {
            if (isCapturePermission(permission)) return;
            super.enforcePermission(permission, pid, uid, message);
        }

        /**
         * AudioRecord asks its Context whether the caller may capture private sources. The base
         * context answers for package "android"/uid 1000 and denies, so the two capture permissions
         * are granted here; the real gate stays on the server side, where uid 2000 is what matters.
         */
        private static boolean isCapturePermission(String permission) {
            return "android.permission.CAPTURE_AUDIO_OUTPUT".equals(permission)
                    || "android.permission.RECORD_AUDIO".equals(permission);
        }

        @Override
        public String getPackageName() {
            return "com.android.shell";
        }

        @Override
        public String getOpPackageName() {
            return "com.android.shell";
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }
    }

    /** Wrap raw PCM into a 44-byte WAV header so the desktop pipeline sees a normal file. */
    private static int wrapWav(String pcmPath, String wavPath) {
        File pcm = new File(pcmPath);
        if (!pcm.exists() || pcm.length() == 0) {
            System.out.println("WARN pcm empty, no wav written");
            return 0;
        }
        long dataLen = pcm.length();
        long byteRate = (long) SAMPLE_RATE * CHANNELS * BITS / 8;
        try (RandomAccessFile in = new RandomAccessFile(pcm, "r");
             RandomAccessFile out = new RandomAccessFile(wavPath, "rw")) {
            out.setLength(0);
            out.writeBytes("RIFF");
            writeIntLE(out, 36 + dataLen);
            out.writeBytes("WAVEfmt ");
            writeIntLE(out, 16);
            writeShortLE(out, 1);                       // PCM
            writeShortLE(out, CHANNELS);
            writeIntLE(out, SAMPLE_RATE);
            writeIntLE(out, (int) byteRate);
            writeShortLE(out, CHANNELS * BITS / 8);
            writeShortLE(out, BITS);
            out.writeBytes("data");
            writeIntLE(out, (int) dataLen);
            byte[] buf = new byte[64 * 1024];
            int read;
            while ((read = in.read(buf)) > 0) out.write(buf, 0, read);
            return (int) dataLen;
        } catch (IOException e) {
            System.out.println("WAV_ERROR " + e);
            return 0;
        }
    }

    private static void writeSidecar(String path, long start, long end, long bytes, int peak, int wavBytes,
                                     long voipBytes, int voipPeak) {
        String json = "{\"sampleRate\":" + SAMPLE_RATE + ",\"channels\":" + CHANNELS
                + ",\"bits\":" + BITS + ",\"startedAt\":" + start + ",\"endedAt\":" + end
                + ",\"pcmBytes\":" + bytes + ",\"wavBytes\":" + wavBytes + ",\"peak\":" + peak
                + ",\"voipPcmBytes\":" + voipBytes + ",\"voipPeak\":" + voipPeak
                + ",\"device\":\"" + android.os.Build.MODEL + "\",\"sdk\":" + android.os.Build.VERSION.SDK_INT
                + "}";
        try (FileOutputStream out = new FileOutputStream(path)) {
            out.write(json.getBytes("UTF-8"));
        } catch (IOException e) {
            System.out.println("SIDECAR_ERROR " + e);
        }
    }

    private static void writeIntLE(RandomAccessFile f, long v) throws IOException {
        f.write((int) (v & 0xFF));
        f.write((int) ((v >> 8) & 0xFF));
        f.write((int) ((v >> 16) & 0xFF));
        f.write((int) ((v >> 24) & 0xFF));
    }

    private static void writeShortLE(RandomAccessFile f, int v) throws IOException {
        f.write(v & 0xFF);
        f.write((v >> 8) & 0xFF);
    }

    /**
     * Mikrofon na czas rozmowy VoIP. Plik `voip.pcm` powstaje tylko wtedy, gdy obca aplikacja
     * (WhatsApp, Telegram) trzyma mikrofon, i zamyka się, gdy go puści — bez tego nagranie
     * rosłoby przez cały dzień, a koniec rozmowy nie miałby żadnego znacznika.
     */
    static final class VoipCapture extends Thread {
        private final String path;
        private final int bufSize;
        private volatile boolean running = true;
        volatile boolean sawCall = false;
        /** Kiedy pierwszy raz otworzyliśmy mikrofon — czas rozmowy VoIP do wpisu w bibliotece. */
        volatile long firstAt = 0L;
        volatile long bytes = 0L;
        /** Ile bajtów faktycznie zapisaliśmy — po tym importer tnie plik na osobne rozmowy. */
        volatile long written = 0L;
        volatile int peak = 0;
        private volatile long goneAt = 0L;
        private AudioRecord record;
        private OutputStream out;

        private final Object audioManager;

        VoipCapture(String path, int bufSize, Object audioManager) {
            super("szuflada-voip");
            this.path = path;
            this.bufSize = bufSize;
            this.audioManager = audioManager;
            setDaemon(true);
        }

        /**
         * Czy system jest w trybie rozmowy internetowej. Lista aktywnych nagrywaczy z `dumpsys audio`
         * bywa niekompletna (13.12: z 11 min rozmowy WhatsApp widocznych było 74 s), a tryb audio
         * zmienia się w momencie rozpoczęcia rozmowy i jest tani do odczytu.
         */
        private boolean inCommunicationMode() {
            return audioMode(audioManager) == 3; // MODE_IN_COMMUNICATION
        }

        long goneForMs() {
            long g = goneAt;
            return g == 0L ? 0L : System.currentTimeMillis() - g;
        }

        void stopAndClose() {
            running = false;
            try {
                join(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            close();
        }

        private void close() {
            if (out != null) {
                System.out.println("VOIP SEG_CLOSE bytes=" + written + " at=" + System.currentTimeMillis());
                try {
                    out.close();
                } catch (IOException ignored) {
                }
                out = null;
            }
            if (record != null) {
                try {
                    record.stop();
                } catch (Throwable ignored) {
                }
                try {
                    record.release();
                } catch (Throwable ignored) {
                }
                record = null;
            }
        }

        @Override
        public void run() {
            byte[] buf = new byte[bufSize];
            while (running) {
                OtherRecorder probe = otherCallRecorder();
                if (probe.dumpFailed) {
                    // Odczyt się nie udał — nie wiemy, czy rozmowa trwa. Zamykanie nagrania
                    // w tej chwili dzieliło jedną rozmowę na dwa wpisy (13.12, przegląd).
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        break;
                    }
                    continue;
                }
                String label = probe.holder == null ? null : probe.holder.toString();
                if (label == null && audioManager != null && inCommunicationMode()) {
                    // Tryb rozmowy internetowej trwa także wtedy, gdy `dumpsys audio` nie pokazuje
                    // klienta nagrywania — bez tego początek rozmowy wypadał z nagrania.
                    label = "tryb-rozmowy/MODE_IN_COMMUNICATION";
                }
                if (label == null) {
                    if (out != null) {
                        close();
                        System.out.println("VOIP end bytes=" + bytes + " peak=" + peak + " at=" + now());
                    }
                    if (sawCall && goneAt == 0L) goneAt = System.currentTimeMillis();
                    try {
                        Thread.sleep(3000);
                    } catch (InterruptedException e) {
                        break;
                    }
                    continue;
                }
                if (!sawCall) System.out.println("VOIP start other=" + label + " at=" + now());
                sawCall = true;
                goneAt = 0L;
                if (!VOIP_CAPTURE) {
                    // Nagrywanie rozmów z komunikatorów jest wyłączone (13.12): Android 12 nie
                    // udostępnia dźwięku rozmowy VoIP, więc plik zawierał tylko sygnał i szum.
                    // Wykrywanie zostaje, bo po nim wiemy, kiedy zakończyć sesję.
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        break;
                    }
                    continue;
                }
                if (out == null) {
                    try {
                        record = buildRecorder(android.media.MediaRecorder.AudioSource.MIC, bufSize);
                        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                            System.out.println("VOIP mic state=" + record.getState());
                            close();
                            Thread.sleep(3000);
                            continue;
                        }
                        // Dopisujemy, nie nadpisujemy: nagrywacz VoIP zamyka się i otwiera przy
                        // każdym zniknięciu drugiego procesu z mikrofonem. Nadpisywanie kasowało
                        // całą rozmowę i zostawiało jej ogon — 13.12 z 5,5 min zostało 31 s.
                        if (firstAt == 0L) firstAt = System.currentTimeMillis();
                        System.out.println("VOIP SEG_OPEN bytes=" + written + " at=" + System.currentTimeMillis());
                        out = new FileOutputStream(path, true);
                        record.startRecording();
                        System.out.println("VOIP mic open at=" + now());
                    } catch (Throwable t) {
                        System.out.println("VOIP mic fail " + t);
                        close();
                        try {
                            Thread.sleep(3000);
                        } catch (InterruptedException e) {
                            break;
                        }
                        continue;
                    }
                }
                long until = System.currentTimeMillis() + 2000L;
                while (running && System.currentTimeMillis() < until) {
                    int read;
                    try {
                        read = record.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
                    } catch (Throwable t) {
                        System.out.println("VOIP read fail " + t);
                        break;
                    }
                    if (read <= 0) continue;
                    try {
                        out.write(buf, 0, read);
                        written += read;
                    } catch (IOException e) {
                        System.out.println("VOIP write fail " + e);
                        close();
                        break;
                    }
                    bytes += read;
                    for (int i = 0; i + 1 < read; i += 2) {
                        int v = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                        int a = Math.abs(v);
                        if (a > peak) peak = a;
                    }
                }
            }
            close();
        }
    }

    /**
     * Kto jeszcze trzyma mikrofon. `dumpsys audio` pokazuje aktywne nagrywacze z pakietem i źródłem,
     * a proces demona ma uprawnienia powłoki, więc może to czytać bez pytania użytkownika.
     * Dla rozmów VoIP to jedyny sygnał „rozmowa trwa”: `VOICE_CALL` przy WhatsAppie milczy.
     */
    /** Tryb audio systemu: 2 = MODE_IN_CALL (rozmowa telefoniczna), 3 = MODE_IN_COMMUNICATION (VoIP). */
    static int audioMode(Object audioManager) {
        if (audioManager == null) return -99;
        try {
            java.lang.reflect.Method m = audioManager.getClass().getMethod("getMode");
            Object v = m.invoke(audioManager);
            return v instanceof Integer ? (Integer) v : -99;
        } catch (Throwable t) {
            return -99;
        }
    }

    /** Wynik odczytu `dumpsys audio`: kto trzyma mikrofon i czy sam odczyt się udał. */
    static final class OtherRecorder {
        final VoipPresence.Holder holder;
        /** Odczyt nie doszedł do skutku — to nie to samo, co „nikt nie nagrywa". */
        final boolean dumpFailed;

        OtherRecorder(VoipPresence.Holder holder, boolean dumpFailed) {
            this.holder = holder;
            this.dumpFailed = dumpFailed;
        }
    }

    static OtherRecorder otherCallRecorder() {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"sh", "-c", "dumpsys audio 2>/dev/null"});
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            StringBuilder dump = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) dump.append(line).append('\n');
            p.waitFor();
            if (dump.length() == 0) return new OtherRecorder(null, true);
            // Ten sam parser co w teście: odrzuca źródła inne niż rozmowa (asystent, notatka
            // głosowa), czego wcześniejsza kopia w demonie nie robiła i przez to powstawały
            // fałszywe wpisy „rozmowa z komunikatora" (13.12, 01:00).
            VoipPresence.Holder holder = VoipPresence.findOtherCall(dump.toString(), "com.android.shell");
            return new OtherRecorder(holder, false);
        } catch (Throwable t) {
            return new OtherRecorder(null, true);
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Czy da się jednocześnie nagrywać mikrofon, gdy trwa `VOICE_CALL`. */
    static String probeConcurrentMic(int bufSize) {
        AudioRecord mic = null;
        try {
            mic = buildRecorder(android.media.MediaRecorder.AudioSource.MIC, bufSize);
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) return "state=" + mic.getState();
            mic.startRecording();
            byte[] b = new byte[Math.min(bufSize, 9600)];
            int read = mic.read(b, 0, b.length, AudioRecord.READ_BLOCKING);
            int peak = 0;
            for (int i = 0; i + 1 < read; i += 2) {
                int v = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
                int a = Math.abs(v);
                if (a > peak) peak = a;
            }
            mic.stop();
            return "ok read=" + read + " peak=" + peak;
        } catch (Throwable t) {
            return "fail " + t;
        } finally {
            if (mic != null) {
                try {
                    mic.release();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String now() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }
}

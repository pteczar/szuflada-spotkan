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
    private static final int BITS = 16;

    private static volatile boolean running = true;

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("USAGE: CallDaemon <session-directory> [call|mic]");
            System.exit(2);
        }
        // Sesja = katalog; nazwy plików są stałe, bo aplikacja czyta je bez zgadywania.
        // Shell nie wejdzie do prywatnego katalogu aplikacji, więc to leży na pamięci współdzielonej.
        final File sessionDir = new File(args[0]);
        //noinspection ResultOfMethodCallIgnored
        sessionDir.mkdirs();
        final String base = new File(sessionDir, "audio").getPath();
        final boolean forceMic = args.length > 1 && "mic".equalsIgnoreCase(args[1]);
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
        long bytes = 0;
        int peak = 0;
        byte[] buf = new byte[bufSize];
        String pcmPath = base + ".pcm";
        try (OutputStream out = new FileOutputStream(pcmPath)) {
            record.startRecording();
            System.out.println("READY " + pcmPath + " state=" + record.getState()
                    + " rec=" + record.getRecordingState() + " minBuf=" + minBuf
                    + " bufFrames=" + record.getBufferSizeInFrames()
                    + (record.getActiveRecordingConfiguration() != null
                        ? " silenced=" + record.getActiveRecordingConfiguration().isClientSilenced() : ""));
            long nextTick = System.currentTimeMillis() + 5000;
            int reads = 0;
            // Auto-stop: dopiero po usłyszanej rozmowie cisza oznacza jej koniec. Bez flagi
            // „widziałem dźwięk” uzbrojenie na cały dzień zamknęłoby się w pierwszej minucie.
            boolean sawAudio = false;
            int windowPeak = 0;
            long silentSince = 0L;
            while (running && !stop.exists()) {
                int read = record.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
                if (reads < 3) {
                    System.out.println("READ#" + reads + " => " + read);
                    reads++;
                }
                if (read < 0) {
                    System.out.println("READ_ERROR " + read);
                    break;
                }
                if (read == 0) {
                    // VOICE_CALL delivers nothing while there is no call; sleep instead of spinning.
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException ie) {
                        break;
                    }
                    if (System.currentTimeMillis() >= nextTick) {
                        System.out.println("TICK bytes=" + bytes + " ms=" + (bytes / (SAMPLE_RATE * 2L) * 1000L)
                                + " peak=" + peak + " window=" + windowPeak + " at=" + now());
                        long nowMs = System.currentTimeMillis();
                        if (windowPeak >= CallSilenceRule.PEAK_THRESHOLD) {
                            sawAudio = true;
                            silentSince = 0L;
                        } else if (sawAudio && silentSince == 0L) {
                            silentSince = nowMs;
                        }
                        windowPeak = 0;
                        if (CallSilenceRule.isCallOver(sawAudio, silentSince == 0L ? 0L : nowMs - silentSince)) {
                            System.out.println("AUTO_STOP silenceMs=" + (nowMs - silentSince) + " at=" + now());
                            new FileOutputStream(stop).close();
                            break;
                        }
                        nextTick = nowMs + 5000;
                    }
                    continue;
                }
                out.write(buf, 0, read);
                for (int i = 0; i + 1 < read; i += 2) {
                    int v = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                    int a = Math.abs(v);
                    if (a > peak) peak = a;
                    if (a > windowPeak) windowPeak = a;
                }
                bytes += read;
                if (System.currentTimeMillis() >= nextTick) {
                    out.flush();
                    System.out.println("TICK bytes=" + bytes + " ms=" + (bytes / (SAMPLE_RATE * 2L) * 1000L)
                            + " peak=" + peak + " window=" + windowPeak + " at=" + now());
                    long nowMs = System.currentTimeMillis();
                    if (windowPeak >= CallSilenceRule.PEAK_THRESHOLD) {
                        sawAudio = true;
                        silentSince = 0L;
                    } else if (sawAudio && silentSince == 0L) {
                        silentSince = nowMs;
                    }
                    windowPeak = 0;
                    if (CallSilenceRule.isCallOver(sawAudio, silentSince == 0L ? 0L : nowMs - silentSince)) {
                        System.out.println("AUTO_STOP silenceMs=" + (nowMs - silentSince) + " at=" + now());
                        out.flush();
                        new FileOutputStream(stop).close();
                        break;
                    }
                    nextTick = nowMs + 5000;
                }
            }
            record.stop();
        } catch (IOException e) {
            System.out.println("IO_ERROR " + e);
        } finally {
            record.release();
        }

        long endedAt = System.currentTimeMillis();
        int written = wrapWav(pcmPath, base + ".wav");
        writeSidecar(base + ".json", startedAt, endedAt, bytes, peak, written);
        System.out.println("DONE bytes=" + bytes + " wav=" + written
                + " wall_ms=" + (endedAt - startedAt));
    }

    /** Build a recorder with a shell-attributed context; without it Android 12 delivers silence. */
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

    private static void writeSidecar(String path, long start, long end, long bytes, int peak, int wavBytes) {
        String json = "{\"sampleRate\":" + SAMPLE_RATE + ",\"channels\":" + CHANNELS
                + ",\"bits\":" + BITS + ",\"startedAt\":" + start + ",\"endedAt\":" + end
                + ",\"pcmBytes\":" + bytes + ",\"wavBytes\":" + wavBytes + ",\"peak\":" + peak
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

    private static String now() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }
}

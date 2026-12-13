package pl.teczar.szuflada.call;

/**
 * Kto trzyma mikrofon — czytane z `dumpsys audio`.
 *
 * Po co: przy rozmowie VoIP strumień `VOICE_CALL` milczy, bo dźwięk idzie przez aplikację, a nie
 * przez sieć telefoniczną. Jedynym wiarygodnym sygnałem „rozmowa trwa" jest to, że WhatsApp czy
 * Telegram trzyma mikrofon. Ten sam sygnał mówi, kiedy rozmowa się skończyła — bo szum pokoju
 * nigdy nie milknie, więc reguła ciszy z nagrywania GSM tutaj nie działa.
 *
 * Format wyjścia (zmierzony na moto g200 5G, Android 12):
 *
 * <pre>
 * riid 551; active? true
 *   session:473 -- source client=VOICE_CALL, dev=1ch 48000Hz ENCODING_PCM_16BIT -- uid:2000
 *   -- patch:76 -- pack:com.android.shell -- silenced:false -- ...
 * </pre>
 */
public final class VoipPresence {

    private VoipPresence() {
    }

    /** Wynik: pakiet i źródło, albo null, gdy żaden obcy nagrywacz nie działa. */
    public static final class Holder {
        public final String pkg;
        public final String source;

        Holder(String pkg, String source) {
            this.pkg = pkg;
            this.source = source;
        }

        @Override
        public String toString() {
            return pkg + "/" + source;
        }
    }

    /**
     * Czy źródło oznacza rozmowę. `HOTWORD` i `VOICE_RECOGNITION` trzeba odrzucić: asystent Google
     * bierze mikrofon co kilka minut i bez tego filtratu każda rozmowa „trwałaby" cały dzień.
     */
    static boolean isCallSource(String source) {
        if (source == null) return false;
        String s = source.toUpperCase(java.util.Locale.US);
        if (s.contains("HOTWORD")) return false;
        if (s.contains("VOICE_RECOGNITION")) return false;
        if (s.contains("UNPROCESSED")) return false;
        return s.contains("VOICE_COMMUNICATION") || s.contains("VOICE_CALL")
                || s.contains("MIC") || s.contains("DEFAULT") || s.contains("CAMCORDER");
    }

    /**
     * Szuka aktywnego nagrywacza innego niż my. `self` to nasz własny pakiet widziany w dumpie
     * (`com.android.shell`, bo demon startuje z powłoki) — bez tego filtratu wykrywalibyśmy siebie.
     */
    public static Holder findOtherCall(String dump, String self) {
        if (dump == null) return null;
        Holder found = null;
        boolean active = false;
        for (String raw : dump.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("riid ")) {
                active = line.contains("active? true");
                continue;
            }
            if (!active || !line.contains("source client=")) continue;
            String source = valueAfter(line, "source client=", ',');
            String pkg = valueAfter(line, "pack:", ' ');
            if (pkg == null || pkg.isEmpty()) continue;
            if (pkg.equals(self)) continue;
            if (!isCallSource(source)) continue;
            found = new Holder(pkg, source);
        }
        return found;
    }

    private static String valueAfter(String text, String marker, char stop) {
        int at = text.indexOf(marker);
        if (at < 0) return null;
        int from = at + marker.length();
        int to = text.indexOf(stop, from);
        if (to < 0) to = text.length();
        return text.substring(from, to).trim();
    }
}

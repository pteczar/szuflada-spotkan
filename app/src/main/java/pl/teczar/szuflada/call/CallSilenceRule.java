package pl.teczar.szuflada.call;

/**
 * Reguła „rozmowa się skończyła”, wyjęta z demona, żeby dała się sprawdzić testem bez telefonu.
 *
 * Dlaczego po ciszy, a nie po stanie telefonu: proces demona nie ma kontekstu aplikacji ani
 * `TelephonyCallback`, więc nie wie o rozłączeniu. Wie natomiast, co dostaje z `VOICE_CALL`:
 * podczas rozmowy strumień ma treść, a po jej zakończeniu lecą same zera (zmierzone: `peak=0`
 * przy `TICK`, gdy nikt nie dzwoni).
 *
 * Warunek „widziałem już dźwięk” jest tu najważniejszy: bez niego uzbrojenie na cały dzień
 * zamknęłoby się po pierwszej minucie ciszy, zanim ktokolwiek zadzwoni.
 */
public final class CallSilenceRule {

    /** Poniżej tego poziomu uznajemy okno za ciszę (PCM 16-bit, pełna skala 32767). */
    public static final int PEAK_THRESHOLD = 300;

    /** Ile ciszy po usłyszanej rozmowie wystarcza, żeby uznać ją za zakończoną. */
    public static final long SILENCE_STOP_MS = 25_000L;

    private CallSilenceRule() {
    }

    public static boolean isCallOver(boolean sawAudio, long silentMs) {
        return sawAudio && silentMs >= SILENCE_STOP_MS;
    }
}

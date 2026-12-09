package pl.teczar.szuflada.text

import java.text.Normalizer
import java.util.Locale

/**
 * Forma wyszukiwawcza tekstu (F07/F12).
 *
 * Ten sam tekst bywa zapisany z polskimi znakami albo bez nich, więc do
 * porównań liczymy wersję: małe litery, bez diakrytyków (ą→a, ć→c, ę→e,
 * ł→l, ń→n, ó→o, ś→s, ź→z, ż→z), sklejone białe znaki. Tekst oryginalny
 * pozostaje nietknięty — normalizujemy wyłącznie kopię do indeksu i filtrów.
 */
object TextNormalizer {

    private val POLISH_LETTERS: Map<Char, Char> = mapOf(
        'ą' to 'a',
        'ć' to 'c',
        'ę' to 'e',
        'ł' to 'l',
        'ń' to 'n',
        'ó' to 'o',
        'ś' to 's',
        'ź' to 'z',
        'ż' to 'z'
    )

    /** Zwraca formę do porównań; puste wejście daje pusty tekst. */
    fun searchForm(s: String): String = searchFormWithMap(s).form

    /**
     * Ta sama forma co [searchForm], ale z mapą na tekst oryginalny.
     *
     * `sourceIndex[i]` to pozycja znaku w `text`, z którego powstał znak `form[i]`.
     * Bez tego trafienie znalezione w formie bez diakrytyków nie dałoby się
     * podświetlić w oryginale — a właśnie to robi karta spotkania.
     */
    fun searchFormWithMap(s: String): SearchFormWithMap {
        if (s.isEmpty()) return SearchFormWithMap("", IntArray(0))

        val out = StringBuilder(s.length)
        val map = ArrayList<Int>(s.length)
        // Spacje sklejamy w jedną; pamiętamy pierwszą z nich, żeby pojedyncza
        // spacja w zapytaniu trafiała w oryginalny ciąg białych znaków.
        var pendingSpaceIndex = -1

        for (index in s.indices) {
            val decomposed = Normalizer.normalize(s[index].lowercase(Locale.ROOT), Normalizer.Form.NFD)
            for (ch in decomposed) {
                if (isCombiningMark(ch)) continue
                if (ch.isWhitespace() || Character.isSpaceChar(ch)) {
                    if (out.isNotEmpty() && pendingSpaceIndex < 0) pendingSpaceIndex = index
                    continue
                }
                if (pendingSpaceIndex >= 0) {
                    out.append(' ')
                    map.add(pendingSpaceIndex)
                    pendingSpaceIndex = -1
                }
                out.append(POLISH_LETTERS[ch] ?: ch)
                map.add(index)
            }
        }
        return SearchFormWithMap(out.toString(), map.toIntArray())
    }

    private fun isCombiningMark(ch: Char): Boolean {
        val type = Character.getType(ch)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }
}

/**
 * Forma wyszukiwawcza tekstu razem z mapą znaków na oryginał.
 * `sourceIndex` ma tyle samo pozycji co `form`.
 */
class SearchFormWithMap(val form: String, val sourceIndex: IntArray)

/**
 * Najczęstsze polskie słowa funkcyjne w formie wyszukiwawczej (już bez
 * diakrytyków). Wspólne dla doboru cytatów i reguł autołączenia.
 */
internal object PolishStopwords {

    val words: Set<String> = setOf(
        "aby", "albo", "ale", "alez", "az", "bardzo", "bez", "bo", "bodaj", "by",
        "byl", "byla", "byli", "bylo", "byly", "byc", "bede", "bedzie", "bedziemy",
        "bedziecie", "beda", "ci", "cie", "ciebie", "co", "cokolwiek", "cos", "czy",
        "czyli", "dla", "do", "dokad", "dosc", "gdy", "gdyby", "gdzie", "go", "i",
        "ich", "ile", "im", "inna", "inne", "inny", "ja", "jak", "jaka", "jakie",
        "jaki", "jako", "jest", "jestem", "jestes", "jestesmy", "jestescie", "sa",
        "jeszcze", "juz", "jego", "jej", "jemu", "jesli", "je", "jeden", "jedna",
        "jedno", "jednak", "kiedy", "kiedys", "kto", "ktora", "ktore", "ktory",
        "ktorego", "ktorej", "ktorym", "ktorych", "ktorzy", "ku", "lecz", "lub",
        "ma", "maja", "mam", "mamy", "macie", "mial", "miala", "mialo", "mieli",
        "miec", "miedzy", "mnie", "mna", "moj", "moja", "moje", "moze", "mozna",
        "mozemy", "moga", "mu", "musi", "musimy", "my", "na", "nad", "nam", "nami",
        "nas", "nasi", "nasz", "nasza", "nasze", "nie", "niego", "niej", "nikt",
        "nim", "nimi", "niz", "no", "o", "obok", "od", "oraz", "on", "ona", "one",
        "oni", "ono", "oto", "owszem", "po", "pod", "podczas", "potem", "poniewaz",
        "poza", "prawda", "prostu", "przed", "przede", "przez", "przy", "raz",
        "razem", "roku", "rowniez", "sam", "sama", "samo", "sie", "sobie", "swoj",
        "swoja", "swoje", "ta", "tak", "taka", "takie", "taki", "takze", "tam",
        "te", "tego", "tej", "ten", "teraz", "tez", "to", "tobie", "toba", "trzeba",
        "tu", "tutaj", "twoj", "twoja", "twoje", "tych", "tym", "tzw", "u", "w",
        "we", "wedlug", "wiec", "wlasnie", "wobec", "wszystko", "z", "za", "zaden",
        "zawsze", "ze", "zeby", "znow", "znowu", "zreszta", "znaczy", "jakby",
        "powiedzmy", "wiesz", "dobra", "dobrze", "okej", "ok"
    )
}

package pl.teczar.szuflada.crypto

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Strażnik kodu obcego (SPAKE2 do parowania).
 *
 * Ten test nie sprawdza matematyki — sprawdza, czy wklejony kod nie zyskał przypadkiem
 * możliwości, których mieć nie powinien: sieci, plików, wywoływania procesów, refleksji
 * albo sięgania do Androida. Dozwolone są wyłącznie trzy importy: BigInteger, MessageDigest
 * i SecureRandom — z nich nie da się nic wysłać ani przeczytać.
 *
 * Test czyta pliki źródłowe wprost z repo, więc każda podmiana wklejonego kodu zatrzyma
 * budowanie, dopóki ktoś świadomie nie poprawi tej listy.
 */
class VendorPurityTest {

    private val dirs = listOf(
        "src/main/java/io/github/dinbtechit/spake2",
        "src/test/java/io/github/dinbtechit/spake2"
    )

    private val allowedImports = setOf(
        "java.math.BigInteger",
        "java.security.MessageDigest",
        "java.security.SecureRandom"
    )

    private val forbidden = listOf(
        "java.net", "java.io", "java.nio.file", "Socket", "URLConnection", "HttpClient",
        "Runtime", "ProcessBuilder", ".exec(", "java.lang.reflect", "Class.forName",
        "System.load", "System.getenv", "System.getProperty", "loadLibrary",
        "android.", "dalvik.", "content://", "java.util.Random"
    )

    @Test
    fun `vendored crypto can only compute numbers`() {
        val files = dirs.map { File(it) }.filter { it.isDirectory }
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".kt") }?.toList() ?: emptyList() }

        assertTrue("brak wklejonego kodu do sprawdzenia — popraw ścieżki w teście", files.isNotEmpty())

        val problems = mutableListOf<String>()
        files.forEach { file ->
            val text = file.readText()
            val imports = text.lineSequence().filter { it.startsWith("import ") }
                .map { it.removePrefix("import ").trim() }.toList()
            imports.filterNot { it in allowedImports }.forEach {
                problems += "${file.name}: niedozwolony import $it"
            }
            forbidden.forEach { token ->
                if (text.contains(token)) problems += "${file.name}: niedozwolony fragment „$token”"
            }
        }
        assertTrue("Kod obcy wyszedł poza samo liczenie:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `allowed imports are exactly the three we audited`() {
        val files = dirs.map { File(it) }.filter { it.isDirectory }
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".kt") }?.toList() ?: emptyList() }
        val imports = files.flatMap { file ->
            file.readLines().filter { it.startsWith("import ") }.map { it.removePrefix("import ").trim() }
        }.toSet()
        assertTrue("zmienił się zestaw importów — trzeba przejrzeć kod od nowa: $imports", imports.all { it in allowedImports })
    }
}

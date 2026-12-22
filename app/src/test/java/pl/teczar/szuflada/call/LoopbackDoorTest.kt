package pl.teczar.szuflada.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Port „drugiej bramy" musi zostać w zakresie dynamicznym i nie może przyjąć śmieciowej wartości
 * z preferencji — inaczej adbd otworzyłby port zarejestrowany (albo żaden).
 */
class LoopbackDoorTest {

    @Test
    fun `random port stays in the dynamic range`() {
        for (seed in 0L..200L) {
            val port = LoopbackDoor.randomPort(Random(seed))
            assertTrue("seed=$seed port=$port", port in LoopbackDoor.MIN_PORT..LoopbackDoor.MAX_PORT)
        }
    }

    @Test
    fun `only stored values from the dynamic range count as ours`() {
        assertFalse(LoopbackDoor.isOurs(0))
        assertFalse(LoopbackDoor.isOurs(5555))
        assertFalse(LoopbackDoor.isOurs(LoopbackDoor.MIN_PORT - 1))
        assertFalse(LoopbackDoor.isOurs(LoopbackDoor.MAX_PORT + 1))
        assertTrue(LoopbackDoor.isOurs(LoopbackDoor.MIN_PORT))
        assertTrue(LoopbackDoor.isOurs(LoopbackDoor.MAX_PORT))
    }

    @Test
    fun `door port never collides with the default adb port`() {
        assertTrue(LoopbackDoor.MIN_PORT > 5555)
    }
}

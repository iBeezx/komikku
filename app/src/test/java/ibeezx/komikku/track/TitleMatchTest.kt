package ibeezx.komikku.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TitleMatchTest {

    @Test
    fun `reads names on the header line`() {
        assertEquals(
            listOf("First Name", "Second Name"),
            alternativeTitles("Story.\n**Alternative Names:** First Name; Second Name"),
        )
    }

    @Test
    fun `reads names listed under the header`() {
        assertEquals(
            listOf("Uno", "Dos"),
            alternativeTitles("Nombres alternativos:\n\n- Uno\n- Dos\n\nMore text"),
        )
    }

    @Test
    fun `finds nothing without a header`() {
        assertEquals(emptyList<String>(), alternativeTitles("An alternative world."))
    }

    @Test
    fun `ignores case, accents and punctuation`() {
        assertTrue(sameTitle("¡La academia está condenada!", "la academia esta condenada"))
    }

    @Test
    fun `tells apart sequels and other series`() {
        assertFalse(sameTitle("Tower of God 2", "Tower of God"))
        assertFalse(sameTitle("Solo Leveling", "Solo Farming in the Tower"))
    }

    @Test
    fun `removes source labels but keeps sequel marks`() {
        assertEquals("Romance ojo por ojo", cleanTitle("[Cuento corto] Romance ojo por ojo (Sin censura)"))
        assertEquals("La torre", cleanTitle("La torre - Sin Censura"))
        assertEquals("La torre (Temporada 2)", cleanTitle("La torre (Temporada 2)"))
        assertEquals("(Oh)", cleanTitle("(Oh)"))
    }
}

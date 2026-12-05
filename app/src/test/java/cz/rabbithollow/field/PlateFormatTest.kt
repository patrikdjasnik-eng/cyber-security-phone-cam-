package cz.rabbithollow.field

import org.junit.Test
import org.junit.Assert.*

class PlateFormatTest {
    @Test fun normalizesStandardPlate(){
        assertEquals("1AB2345",PlateFormat.candidate(listOf("1ab 2345")))
        assertEquals("1A22345",PlateFormat.candidate(listOf("1A2 2345")))
    }
    @Test fun rejectsIncompleteAndAmbiguous(){
        assertNull(PlateFormat.candidate(listOf("1AB 234","ABC1234")))
        assertNull(PlateFormat.candidate(listOf("1AB2345","2AB2345")))
    }
    @Test fun doesNotGuessCharacters(){
        assertNull(PlateFormat.candidate(listOf("IAB2345")))
        assertNull(PlateFormat.candidate(listOf("1AB23O5")))
    }
}

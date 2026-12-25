package uk.terry.terrytv.pc

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class PcTest {
    /** Logins go in stream addresses; Android escapes a space as %20, Java's own encoder as +. */
    @Test fun loginsAreEscapedAsOnAndroid() {
        assertEquals("p%2Fw%20d%26%2B", Uri.encode("p/w d&+"))
    }

    @Test fun trackLanguagesReadAsWords() {
        assertEquals(listOf("English", "French", "French", "German", "Welsh", "Unknown"), listOf("eng", "fre", "fr", "ger", "wel", "und").map(::languageName))
    }

    @Test fun volumeAndWindowSizeAreKept() {
        val dir = Files.createTempDirectory("terrytv").toFile()
        PcPrefs(dir).set("volume", 35)
        assertEquals(35, PcPrefs(dir).int("volume", 100))
        assertEquals(1360, PcPrefs(dir).int("width", 1360))
        dir.deleteRecursively()
    }
}

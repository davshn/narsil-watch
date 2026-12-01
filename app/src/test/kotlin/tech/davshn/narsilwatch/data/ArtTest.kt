package tech.davshn.narsilwatch.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtTest {
    private val assets = "https://raw.githubusercontent.com/davshn/narsil-pet/main/assets"

    @Test
    fun `takes the drawings Narsil publishes`() {
        assertTrue(Art.isNarsilUrl("$assets/base-oscuro.png"))
        assertTrue(Art.isNarsilUrl("$assets/etapa4/necesita-claro.png"))
    }

    @Test
    fun `refuses any address that is not a drawing on Narsil's main branch`() {
        val refused = listOf(
            "https://raw.githubusercontent.com/davshn/narsil-pet/../../other/repo/main/assets/base-oscuro.png",
            "https://raw.githubusercontent.com/davshn/narsil-pet/main/assets/%2e%2e/%2e%2e/base-oscuro.png",
            "https://raw.githubusercontent.com/davshn/narsil-pet/0123abc/assets/base-oscuro.png",
            "https://raw.githubusercontent.com/davshn/narsil-pet/main/assets/a/b/base-oscuro.png",
            "https://raw.githubusercontent.com/davshn/narsil-pet/main/assets/base-oscuro.png?x=1",
            "https://raw.githubusercontent.com/davshn/narsil-pet/main/assets/base.png",
            "https://raw.githubusercontent.com/davshn/narsil-pet-fork/main/assets/base-oscuro.png",
            "https://raw.githubusercontent.com.example.org/davshn/narsil-pet/main/assets/base-oscuro.png",
            "http://raw.githubusercontent.com/davshn/narsil-pet/main/assets/base-oscuro.png",
            "$assets/base-oscuro.png\n",
            "",
        )
        refused.forEach { assertFalse(it, Art.isNarsilUrl(it)) }
    }

    @Test
    fun `takes a small PNG and refuses anything else`() {
        assertTrue(Art.isDrawing(png(width = 91, height = 150)))
        assertFalse("too wide", Art.isDrawing(png(width = 513, height = 150)))
        assertFalse("too tall", Art.isDrawing(png(width = 91, height = 100_000)))
        assertFalse("no size", Art.isDrawing(png(width = 0, height = 150)))
        assertFalse("negative size", Art.isDrawing(png(width = -1, height = 150)))
        assertFalse("cut short", Art.isDrawing(png(width = 91, height = 150).copyOf(20)))
        assertFalse("not a PNG", Art.isDrawing("<html>not a drawing at all</html>".toByteArray()))
        assertFalse("empty", Art.isDrawing(ByteArray(0)))
    }

    private fun png(width: Int, height: Int): ByteArray =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13) +
            "IHDR".toByteArray() + int(width) + int(height) + byteArrayOf(8, 6, 0, 0, 0)

    private fun int(value: Int) =
        byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
}

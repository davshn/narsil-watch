package tech.davshn.narsilwatch.data

// What the watch accepts as Narsil's drawing. The address and the bytes come
// from the topic and the network, so both are checked before anything is kept.
object Art {
    // assets/<pose>-oscuro.png, or assets/etapa<N>/<pose>-oscuro.png, on main
    // only: any other branch, path or host is not Narsil's.
    private val URL = Regex(
        "https://raw\\.githubusercontent\\.com/davshn/narsil-pet/main/assets/(?:[a-z0-9]+/)?[a-z0-9]+-(?:claro|oscuro)\\.png",
    )
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private const val IHDR_END = 24
    private const val MAX_SIDE = 512

    fun isNarsilUrl(url: String): Boolean = URL.matches(url)

    // A PNG that says it is no larger than MAX_SIDE on either side.
    fun isDrawing(bytes: ByteArray): Boolean {
        if (bytes.size < IHDR_END) return false
        if (!bytes.copyOfRange(0, SIGNATURE.size).contentEquals(SIGNATURE)) return false
        if (String(bytes, 12, 4, Charsets.US_ASCII) != "IHDR") return false
        return int(bytes, 16) in 1..MAX_SIDE && int(bytes, 20) in 1..MAX_SIDE
    }

    private fun int(bytes: ByteArray, at: Int): Int =
        ((bytes[at].toInt() and 0xFF) shl 24) or
            ((bytes[at + 1].toInt() and 0xFF) shl 16) or
            ((bytes[at + 2].toInt() and 0xFF) shl 8) or
            (bytes[at + 3].toInt() and 0xFF)
}

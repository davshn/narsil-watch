package tech.davshn.narsilwatch.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import tech.davshn.narsilwatch.domain.NarsilState

sealed interface StatusResult {
    data class Ok(val state: NarsilState) : StatusResult

    // the topic holds no state yet, or only noise
    data object Empty : StatusResult

    // sealed, and the watch has no key or the wrong one; or in the clear,
    // and the watch has a key
    data object NeedsKey : StatusResult

    // ntfy.sh did not answer, or refused: nothing is known about the topic
    data object Unreachable : StatusResult
}

// One ntfy poll answer (a JSON message per line) turned into Narsil's state.
object StatusParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(ntfyLines: String, key: String?): StatusResult {
        val message = ntfyLines.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line -> objectOf(line) }
            .filter { it.text("event") == "message" }
            .lastOrNull()
            ?.text("message")
            ?: return StatusResult.Empty
        val body = if (message.startsWith(Seal.PREFIX)) {
            val inside = key?.let { Seal.unseal(it, message) } ?: return StatusResult.NeedsKey
            // what goes inside the seal is { message } (sealedPayload)
            objectOf(inside)?.text("message") ?: return StatusResult.Empty
        } else {
            // with a key, only what the key sealed counts: anyone who knows
            // the topic can write on it in the clear
            if (key != null) return StatusResult.NeedsKey
            message
        }
        return try {
            StatusResult.Ok(json.decodeFromString<NarsilState>(body))
        } catch (_: SerializationException) {
            StatusResult.Empty
        } catch (_: IllegalArgumentException) {
            StatusResult.Empty
        }
    }

    // null for anything but a plain value: anyone who knows the topic can
    // write on it, so an object or a list here must not throw
    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

    private fun objectOf(text: String): JsonObject? = try {
        json.parseToJsonElement(text).jsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

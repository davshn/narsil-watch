package tech.davshn.narsilwatch.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Keeps Narsil's key encrypted at rest with a key that never leaves the
// watch's keystore: "ks1:" + base64url of iv (12) | ciphertext and tag.
object KeyVault {
    const val PREFIX = "ks1:"
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "narsil-key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV = 12
    private const val TAG_BITS = 128

    // null when the keystore refuses: the key is then not kept at all.
    fun wrap(plain: String): String? = guarded {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(sealed)
    }

    // null when the keystore no longer opens it: the key must be typed again.
    fun unwrap(wrapped: String): String? {
        if (!wrapped.startsWith(PREFIX)) return null
        return guarded {
            val bytes = Base64.getUrlDecoder().decode(wrapped.removePrefix(PREFIX))
            if (bytes.size <= IV) return@guarded null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(TAG_BITS, bytes, 0, IV))
            String(cipher.doFinal(bytes, IV, bytes.size - IV), Charsets.UTF_8)
        }
    }

    @Synchronized
    private fun guarded(block: () -> String?): String? = try {
        block()
    } catch (_: IOException) {
        null
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}

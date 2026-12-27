package app.awo.smart

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.awo.data.Prefs
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the user's API key, encrypted with a key that never leaves the phone's secure hardware. */
object Vault {
    private const val NAME = "awo-online"; private const val SLOT = "onlineKey"

    fun has(context: Context) = Prefs(context).string(SLOT) != null
    fun clear(context: Context) = Prefs(context).set(SLOT, null as String?)

    fun put(context: Context, secret: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        Prefs(context).set(SLOT, Base64.encodeToString(c.iv + c.doFinal(secret.toByteArray()), Base64.NO_WRAP))
    }

    /** Null when there is none, or it can't be read any more (the phone's lock was reset). */
    fun get(context: Context): String? = runCatching {
        val b = Base64.decode(Prefs(context).string(SLOT) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
}

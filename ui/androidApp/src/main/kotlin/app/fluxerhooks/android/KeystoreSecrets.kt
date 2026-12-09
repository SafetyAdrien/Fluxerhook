package app.fluxerhooks.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import uniffi.fluxerhooks.SecretStorage

/**
 * Secrets (tokens) chiffrés en AES-256-GCM par une clé du Keystore Android, qui ne quitte jamais
 * le matériel sécurisé de l'appareil. Seuls les textes chiffrés sont dans les préférences de l'app.
 */
class KeystoreSecrets(context: Context) : SecretStorage {
    private val prefs = context.getSharedPreferences("fluxerhooks_secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /**
     * Tokens déjà déchiffrés, gardés dans la mémoire du processus : un déchiffrement par le
     * Keystore (appel au système) par token et par lancement, au lieu d'un à chaque requête.
     */
    private val plain = HashMap<String, String?>()

    @Synchronized
    override fun get(key: String): String? {
        if (plain.containsKey(key)) return plain[key]
        return decrypt(key).also { plain[key] = it }
    }

    private fun decrypt(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
            String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE), Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    override fun set(key: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(key, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
        plain[key] = value
    }

    @Synchronized
    override fun delete(key: String) {
        plain[key] = null
        prefs.edit().remove(key).apply()
    }

    private companion object {
        const val ALIAS = "fluxerhooks_secrets_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}

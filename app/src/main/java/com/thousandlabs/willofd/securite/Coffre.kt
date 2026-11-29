package com.thousandlabs.willofd.securite

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Chiffrement local des données sensibles (historique, favoris, onglets, file de téléchargements).
 *
 * La clé AES-256 est créée dans le coffre matériel d'Android (Android Keystore) : elle ne quitte jamais
 * la puce de sécurité du téléphone et ne peut pas être copiée, même par quelqu'un qui récupère les fichiers.
 * Chaque enregistrement est chiffré en AES-GCM, qui détecte aussi toute modification du fichier.
 */
object Coffre {
    private const val ALIAS = "willofd_coffre_v1"
    private const val ENTETE = "WOD1:"
    private const val TAG_BITS = 128

    @Volatile private var cle: SecretKey? = null

    @Synchronized
    private fun cle(): SecretKey {
        cle?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existante = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        val k = existante ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generateKey()
        }
        cle = k
        return k
    }

    /** Texte chiffré, préfixé pour être reconnu ; en cas d'échec du coffre matériel, rien n'est écrit en clair. */
    fun chiffrer(texte: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, cle())
        val iv = c.iv
        val donnees = c.doFinal(texte.toByteArray(Charsets.UTF_8))
        val tout = ByteArray(1 + iv.size + donnees.size)
        tout[0] = iv.size.toByte()
        System.arraycopy(iv, 0, tout, 1, iv.size)
        System.arraycopy(donnees, 0, tout, 1 + iv.size, donnees.size)
        return ENTETE + Base64.encodeToString(tout, Base64.NO_WRAP)
    }

    fun estChiffre(texte: String): Boolean = texte.startsWith(ENTETE)

    /**
     * Texte en clair. Les anciennes données non chiffrées (versions précédentes) sont lues telles quelles,
     * puis réécrites chiffrées par l'appelant.
     */
    fun dechiffrer(texte: String): String {
        if (!estChiffre(texte)) return texte
        val tout = Base64.decode(texte.removePrefix(ENTETE), Base64.NO_WRAP)
        val n = tout[0].toInt()
        require(n in 12..16 && tout.size > 1 + n)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, cle(), GCMParameterSpec(TAG_BITS, tout, 1, n))
        return String(c.doFinal(tout, 1 + n, tout.size - 1 - n), Charsets.UTF_8)
    }
}

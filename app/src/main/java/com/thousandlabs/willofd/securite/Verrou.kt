package com.thousandlabs.willofd.securite

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.thousandlabs.willofd.donnees.Reglages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Verrouillage optionnel par code (4 à 12 chiffres) et empreinte.
 * Il est désactivable dans les Réglages. Par défaut il ne verrouille qu'à l'ouverture ; une absence prolongée
 * ou la sortie de l'application peuvent aussi verrouiller si cette option est choisie.
 */
object Verrou {
    private lateinit var sp: SharedPreferences
    private const val ITERATIONS_ANCIENNES = 60_000
    private const val ITERATIONS = 210_000
    private const val ALIAS_HMAC = "willofd_verrou_v2"
    private const val UNE_HEURE = 3_600_000L

    private val _verrouille = MutableStateFlow(false)
    val verrouille: StateFlow<Boolean> = _verrouille.asStateFlow()

    private var sortie = 0L

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences("verrou", Context.MODE_PRIVATE)
        // Démarrage de l'application : verrouillée seulement si l'option est active et un code défini.
        _verrouille.value = actif
    }

    val actif: Boolean get() = Reglages.verrouActif && sp.contains("empreinte")

    private fun deriver(code: String, sel: ByteArray, iterations: Int): ByteArray {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return f.generateSecret(PBEKeySpec(code.toCharArray(), sel, iterations, 256)).encoded
    }

    /**
     * Clé HMAC enfermée dans la puce de sécurité du téléphone : l'empreinte du code en dépend.
     * Même en copiant les fichiers de l'application, il est impossible d'essayer les codes ailleurs que sur ce téléphone,
     * où chaque essai passe par l'attente imposée.
     */
    private fun cleMaterielle(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS_HMAC, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS_HMAC, KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
    }

    private fun sceller(derive: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(cleMaterielle()); doFinal(derive) }

    private fun empreinte(code: String, sel: ByteArray): ByteArray = sceller(deriver(code, sel, ITERATIONS))

    fun definir(code: String) {
        val sel = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val e = empreinte(code, sel)
        sp.edit()
            .putString("sel", android.util.Base64.encodeToString(sel, android.util.Base64.NO_WRAP))
            .putString("empreinte", android.util.Base64.encodeToString(e, android.util.Base64.NO_WRAP))
            .putInt("format", 2)
            .putInt("echecs", 0)
            .remove("bloque_jusqua")
            .remove("bloque_ancre")
            .remove("bloque_duree")
            .apply()
        Reglages.verrouActif = true
    }

    fun desactiver() {
        sp.edit().clear().apply()
        Reglages.verrouActif = false
        Reglages.biometrie = false
        _verrouille.value = false
    }

    /**
     * Attente imposée (ms) après plusieurs échecs. Elle est comptée à la fois sur l'horloge et sur le temps écoulé
     * depuis le démarrage du téléphone : changer l'heure ne la raccourcit pas, et un redémarrage la fait repartir.
     */
    fun attente(): Long {
        val duree = sp.getLong("bloque_duree", 0L)
        if (duree <= 0L) return 0L
        val maintenant = SystemClock.elapsedRealtime()
        var ancre = sp.getLong("bloque_ancre", 0L)
        if (ancre > maintenant) {
            // Le téléphone a redémarré : l'attente repart de zéro.
            ancre = maintenant
            sp.edit().putLong("bloque_ancre", ancre).apply()
        }
        val resteMonotone = ancre + duree - maintenant
        val resteHorloge = sp.getLong("bloque_jusqua", 0L) - System.currentTimeMillis()
        val reste = maxOf(resteMonotone, resteHorloge.coerceAtMost(duree))
        return if (reste > 0) reste else 0L
    }

    fun verifier(code: String): Boolean {
        if (attente() > 0) return false
        val sel = android.util.Base64.decode(sp.getString("sel", "") ?: "", android.util.Base64.NO_WRAP)
        val attendu = android.util.Base64.decode(sp.getString("empreinte", "") ?: "", android.util.Base64.NO_WRAP)
        if (sel.isEmpty() || attendu.isEmpty()) return false
        val ancien = sp.getInt("format", 1) < 2
        val ok = runCatching {
            val calcule = if (ancien) deriver(code, sel, ITERATIONS_ANCIENNES) else empreinte(code, sel)
            MessageDigest.isEqual(calcule, attendu)
        }.getOrDefault(false)
        if (ok) {
            sp.edit().putInt("echecs", 0).remove("bloque_jusqua").remove("bloque_ancre").remove("bloque_duree").apply()
            // Code défini avec une version précédente : il est renforcé dès qu'il est saisi correctement.
            if (ancien) runCatching { definir(code) }
        } else {
            val echecs = sp.getInt("echecs", 0) + 1
            val e = sp.edit().putInt("echecs", echecs)
            if (echecs >= 5) {
                val duree = (30_000L * (echecs - 4)).coerceAtMost(UNE_HEURE)
                e.putLong("bloque_duree", duree)
                    .putLong("bloque_ancre", SystemClock.elapsedRealtime())
                    .putLong("bloque_jusqua", System.currentTimeMillis() + duree)
            }
            e.apply()
        }
        return ok
    }

    fun deverrouiller() { _verrouille.value = false }

    fun verrouillerMaintenant() { if (actif) _verrouille.value = true }

    fun surSortie() {
        sortie = SystemClock.elapsedRealtime()
        if (actif && Reglages.verrouDelai == 3) _verrouille.value = true
    }

    /** Retour dans l'application : verrouillage après le délai choisi. */
    fun surRetour() {
        if (!actif || sortie == 0L) return
        val delai = when (Reglages.verrouDelai) { 1 -> 5 * 60_000L; 2 -> 30 * 60_000L; 3 -> 0L; else -> return }
        if (SystemClock.elapsedRealtime() - sortie >= delai) _verrouille.value = true
    }
}

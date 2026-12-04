package com.thousandlabs.willofd

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import com.thousandlabs.willofd.navigateur.Retelechargement

/**
 * Point d'entrée des demandes de retéléchargement envoyées par Rio Poneglyph.
 *
 * - Ouverture réservée aux applications signées avec la clé Thousand Labs (permission de niveau signature
 *   déclarée dans le manifeste).
 * - Double contrôle : l'appelant doit être Rio Poneglyph elle-même, avec exactement la même signature.
 * - Rio Poneglyph n'envoie aucun fichier : seulement, pour chaque élément, sa page d'origine ou des indices de
 *   recherche. Will of D n'obtient aucun accès au coffre.
 */
class ActiviteRetelechargement : Activity() {

    companion object {
        const val ACTION = "com.thousandlabs.willofd.action.RETELECHARGER"
        const val EXTRA_DEMANDES = "demandes"
        private const val RIO = "com.thousandlabs.rioponeglyph"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val accepte = runCatching { traiter() }.getOrDefault(false)
        setResult(if (accepte) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    private fun traiter(): Boolean {
        if (intent?.action != ACTION) return false
        // L'appelant n'est connu que lorsqu'il attend une réponse : Rio Poneglyph l'exige toujours.
        val appelant = callingPackage ?: return false
        if (appelant != RIO) return false
        if (packageManager.checkSignatures(packageName, RIO) != PackageManager.SIGNATURE_MATCH) return false
        val texte = intent.getStringExtra(EXTRA_DEMANDES)?.takeIf { it.length <= 256 * 1024 } ?: return false
        val demandes = Retelechargement.lire(texte)
        if (demandes.isEmpty()) return false
        Retelechargement.mettreEnAttente(demandes)
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_RETELECHARGEMENT, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        return true
    }
}

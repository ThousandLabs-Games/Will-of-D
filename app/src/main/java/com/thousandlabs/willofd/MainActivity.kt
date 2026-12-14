package com.thousandlabs.willofd

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import com.thousandlabs.willofd.donnees.Reglages
import com.thousandlabs.willofd.navigateur.Navigateur
import com.thousandlabs.willofd.navigateur.Retelechargement
import com.thousandlabs.willofd.protection.Confidentialite
import com.thousandlabs.willofd.securite.Verrou
import com.thousandlabs.willofd.ui.Racine
import com.thousandlabs.willofd.ui.theme.ThemeWill

class MainActivity : FragmentActivity() {

    companion object {
        const val EXTRA_ECRAN = "ecran"
        const val EXTRA_RETELECHARGEMENT = "retelechargement"

        /** Vrai tant que l'écran de Will of D existe : l'icône ne change pas pendant ce temps. */
        @Volatile var vivante = false

        /** Vrai quand Will of D est à l'écran. */
        @Volatile var auPremierPlan = false

        /** Moment du passage en arrière-plan (0 : à l'écran ou fermée). */
        @Volatile var arrierePlanDepuis = 0L
    }

    /** Écran demandé depuis une notification (téléchargements). */
    val ecranDemande = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vivante = true
        appliquerCaptures()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        traiter(intent)
        setContent {
            ThemeWill {
                Racine(this)
            }
        }
    }

    fun appliquerCaptures() {
        if (Reglages.capturesBloquees) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Verrouillage actif : l'aperçu de la page n'apparaît jamais dans les applications récentes.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!(Reglages.capturesBloquees || Verrou.actif))
    }

    override fun onStart() {
        super.onStart()
        auPremierPlan = true
        arrierePlanDepuis = 0L
    }

    override fun onResume() {
        super.onResume()
        appliquerCaptures()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        traiter(intent)
    }

    /** Lien reçu d'une autre application pendant que Will of D est verrouillée : ouvert après le déverrouillage. */
    private var lienEnAttente: String? = null

    fun ouvrirLienEnAttente() {
        // Demandes de Rio Poneglyph : jamais traitées derrière l'écran de verrouillage.
        val demandes = Retelechargement.prendre()
        if (demandes.isNotEmpty()) {
            Navigateur.restaurer()
            val n = Retelechargement.ouvrir(demandes)
            if (n > 0) Navigateur.signaler("$n onglet(s) ouvert(s) depuis Rio Poneglyph : relancez le téléchargement dans la qualité voulue.")
        }
        val url = lienEnAttente ?: return
        lienEnAttente = null
        Navigateur.restaurer()
        if (Navigateur.onglet.estAccueil) Navigateur.ouvrir(url) else Navigateur.nouvelOnglet(url)
    }

    // Une demande mal formée envoyée par une autre application ne doit jamais faire planter Will of D.
    private fun traiter(i: Intent?) { runCatching { traiterDemande(i) } }

    private fun traiterDemande(i: Intent?) {
        if (i == null) return
        i.getStringExtra(EXTRA_ECRAN)?.takeIf { it == "telechargements" }?.let { ecranDemande.value = it }
        if (i.getBooleanExtra(EXTRA_RETELECHARGEMENT, false)) {
            ecranDemande.value = "navigateur"
            if (!Verrou.verrouille.value) ouvrirLienEnAttente()
            return
        }
        val lien = when (i.action) {
            Intent.ACTION_VIEW -> i.dataString
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { t ->
                Regex("https?://\\S+").find(t)?.value ?: t
            }
            else -> null
        }
        if (!lien.isNullOrBlank()) {
            Navigateur.restaurer()
            val url = Navigateur.versUrl(lien.take(8192)) ?: return
            lienEnAttente = url
            // Verrouillée : aucune page n'est chargée derrière l'écran de verrouillage.
            if (!Verrou.verrouille.value) ouvrirLienEnAttente()
        }
    }

    override fun onStop() {
        super.onStop()
        auPremierPlan = false
        if (!isChangingConfigurations) arrierePlanDepuis = System.currentTimeMillis()
        runCatching { Navigateur.enregistrer() }
        if (!isChangingConfigurations && IconeDuMoment.aChanger(this)) runCatching { IconeDuMoment.programmerBientot(applicationContext) }
    }

    override fun onDestroy() {
        if (isFinishing && Reglages.effacerALaSortie) Confidentialite.effacerDonnees(applicationContext)
        if (!isChangingConfigurations) vivante = false
        if (isFinishing && !isChangingConfigurations) runCatching { IconeDuMoment.appliquer(applicationContext) }
        super.onDestroy()
    }
}

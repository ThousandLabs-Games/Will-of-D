package com.thousandlabs.willofd.telechargement

import com.thousandlabs.willofd.securite.Coffre
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.thousandlabs.willofd.depot.Depot
import com.thousandlabs.willofd.donnees.Reglages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.util.UUID

/**
 * File des téléchargements : en série (un à la fois) ou en parallèle (jusqu'à 4),
 * reprise après interruption, publication atomique dans le dépôt une fois terminé.
 */
object Telechargeur {
    private lateinit var appli: Context
    private lateinit var fichierFile: File
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val travaux = HashMap<String, Job>()
    private val verrou = Any()
    @Volatile private var pret = false

    private val _taches = MutableStateFlow<List<Tache>>(emptyList())
    val taches: StateFlow<List<Tache>> = _taches.asStateFlow()

    /** Raison d'une mise en pause demandée (pour ne pas la confondre avec une annulation). */
    private val pauses = HashSet<String>()
    private val annulations = HashSet<String>()
    private val derniereMaj = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Reprise automatique après une coupure : nombre d'essais, heure du prochain essai, échecs à relancer au retour du réseau. */
    private const val TENTATIVES_MAX = 30
    private val tentatives = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val pasAvant = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val echecsReseau = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Erreur passagère (réseau coupé, appli mise en veille, serveur surchargé) : le téléchargement est relancé seul. */
    private fun passagere(e: Throwable): Boolean = when (e) {
        is RefusSite -> e.code == 408 || e.code == 429 || e.code in 500..599
        is java.io.IOException -> true
        else -> false
    }

    private fun oublierEssais(id: String) {
        tentatives.remove(id)
        pasAvant.remove(id)
        echecsReseau.remove(id)
    }

    /** Retour du réseau : les essais en attente partent tout de suite, les échecs dus au réseau sont relancés. */
    private fun reseauRevenu() {
        pasAvant.clear()
        if (echecsReseau.isNotEmpty()) {
            val ids = HashSet(echecsReseau)
            echecsReseau.clear()
            synchronized(verrou) {
                _taches.value = _taches.value.map {
                    if (it.id in ids && it.etat == EtatTache.ECHEC) it.copy(etat = EtatTache.ATTENTE, detail = "Réseau revenu : reprise") else it
                }
                sauver()
            }
            ids.forEach { tentatives.remove(it) }
            ServiceTelechargement.demarrer(appli)
        }
        planifier()
    }

    fun init(context: Context) {
        if (pret) return
        appli = context.applicationContext
        fichierFile = File(appli.filesDir, "taches.json")
        Depot.init(appli)
        // Après un arrêt du téléphone ou de l'application, les tâches interrompues reprennent.
        _taches.value = lire().map { if (it.etat == EtatTache.EN_COURS) it.copy(etat = EtatTache.ATTENTE, detail = "Reprise") else it }
        pret = true
        runCatching {
            val cm = appli.getSystemService(ConnectivityManager::class.java)
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { reseauRevenu() }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { planifier() }
            })
        }
        planifier()
    }

    private fun lire(): List<Tache> = runCatching {
        val a = JSONArray(Coffre.dechiffrer(fichierFile.readText()))
        List(a.length()) { Tache.depuisJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun sauver() {
        val a = JSONArray()
        _taches.value.forEach { a.put(it.versJson()) }
        runCatching {
            val tmp = File(fichierFile.path + ".tmp")
            tmp.writeText(Coffre.chiffrer(a.toString()))
            tmp.renameTo(fichierFile)
        }
    }

    private fun modifier(id: String, sauvegarder: Boolean = true, f: (Tache) -> Tache) {
        synchronized(verrou) {
            _taches.value = _taches.value.map { if (it.id == id) f(it) else it }
            if (sauvegarder) sauver()
        }
    }

    fun nouvelId(): String = UUID.randomUUID().toString()

    fun ajouter(t: Tache) {
        synchronized(verrou) {
            _taches.value = _taches.value + t
            sauver()
        }
        ServiceTelechargement.demarrer(appli)
        planifier()
    }

    private fun wifiDisponible(): Boolean = runCatching {
        val cm = appli.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)

    /** Lance autant de tâches que le mode choisi l'autorise (1 en série, jusqu'à 4 en parallèle). */
    fun planifier() {
        if (!pret) return
        val aLancer = ArrayList<Tache>()
        synchronized(verrou) {
            val wifi = !Reglages.wifiSeulement || wifiDisponible()
            if (!wifi) {
                _taches.value = _taches.value.map { if (it.etat == EtatTache.ATTENTE) it.copy(detail = "En attente du Wi-Fi") else it }
                return
            }
            var libres = Reglages.simultanes - travaux.size
            val maintenant = System.currentTimeMillis()
            for (t in _taches.value.sortedBy { it.cree }) {
                if (libres <= 0) break
                if (t.etat == EtatTache.ATTENTE && t.id !in travaux && (pasAvant[t.id] ?: 0L) <= maintenant) {
                    aLancer.add(t)
                    libres--
                }
            }
            aLancer.forEach { t ->
                _taches.value = _taches.value.map { if (it.id == t.id) it.copy(etat = EtatTache.EN_COURS, detail = "Démarrage") else it }
                travaux[t.id] = portee.launch { executer(t.id) }
            }
            if (aLancer.isNotEmpty()) sauver()
        }
        if (aLancer.isNotEmpty()) ServiceTelechargement.demarrer(appli)
    }

    private suspend fun executer(id: String) {
        val t = _taches.value.firstOrNull { it.id == id } ?: return
        val dossier = Depot.dossierEnCours(id)
        val avance: Avancement = { fraction, octets, texte ->
            val maintenant = System.currentTimeMillis()
            val dernier = derniereMaj[id] ?: 0L
            if (maintenant - dernier > 350 || fraction == 1f) {
                derniereMaj[id] = maintenant
                modifier(id, sauvegarder = false) {
                    it.copy(progression = fraction ?: -1f, octets = octets, detail = texte)
                }
            }
        }
        try {
            var basseDefinition = 0
            var miseEnPage = ""
            val fichiers: List<String> = if (t.pages) {
                MoteurPages.telecharger(t, dossier, avance).also { basseDefinition = it.basseDefinition; miseEnPage = it.miseEnPage }.noms
            } else when (t.genreMedia) {
                GenreMedia.HLS -> listOf(MoteurHls.telecharger(t, dossier, avance))
                GenreMedia.DASH -> listOf(MoteurDash.telecharger(t, dossier, avance))
                else -> listOf(MoteurDirect.telecharger(t, dossier, avance))
            }
            Depot.publier(
                id = id,
                type = if (t.pages) "pages" else "video",
                titre = t.titre,
                serie = t.serie,
                cleSerie = t.cleSerie,
                cleElement = t.cleElement,
                numero = t.numero,
                partie = t.partie,
                sens = t.sens,
                fichiers = fichiers,
                source = t.pageUrl.ifBlank { t.referer },
                remplace = t.remplace,
                miseEnPage = miseEnPage,
                aVerifier = Reglages.verifierAvantEnvoi
            )
            synchronized(verrou) {
                _taches.value = _taches.value.filter { it.id != id }
                sauver()
            }
            oublierEssais(id)
            Notifications.termine(appli, t.titre, t.pages, basseDefinition, aVerifier = Depot.estAVerifier(id))
        } catch (e: CancellationException) {
            val pause = synchronized(verrou) { pauses.remove(id) }
            val annule = synchronized(verrou) { annulations.remove(id) }
            if (annule) {
                Depot.effacerEnCours(id)
            } else if (pause) {
                modifier(id) { it.copy(etat = EtatTache.PAUSE, detail = "En pause") }
            }
            throw e
        } catch (e: Throwable) {
            val n = (tentatives[id] ?: 0) + 1
            if (passagere(e) && n < TENTATIVES_MAX) {
                // Nouvel essai automatique, de plus en plus espacé (3 s, 6 s… jusqu'à 1 min) ; tout de suite si le réseau revient.
                tentatives[id] = n
                val attente = minOf(60_000L, 3_000L * n)
                pasAvant[id] = System.currentTimeMillis() + attente
                modifier(id) { it.copy(etat = EtatTache.ATTENTE, detail = "Connexion perdue : reprise automatique (essai $n)") }
                portee.launch { kotlinx.coroutines.delay(attente + 200); planifier() }
                return
            }
            if (passagere(e)) echecsReseau.add(id)
            val message = when (e) {
                is RefusSite -> e.message ?: "Le site a refusé le téléchargement."
                is java.net.UnknownHostException -> "Pas de connexion Internet."
                is java.net.SocketTimeoutException -> "Le site ne répond plus. Réessayez plus tard."
                is java.io.IOException -> "Connexion interrompue (${e.message ?: "erreur réseau"}). Touchez Réessayer : le téléchargement reprendra."
                else -> "Échec : ${e.message ?: e.javaClass.simpleName}"
            }
            modifier(id) { it.copy(etat = EtatTache.ECHEC, detail = message, manquantes = (e as? PagesManquantes)?.nb ?: 0) }
            Notifications.echec(appli, t.titre, message)
        } finally {
            synchronized(verrou) { travaux.remove(id) }
            derniereMaj.remove(id)
            planifier()
        }
    }

    fun pause(id: String) {
        val job = synchronized(verrou) {
            pauses.add(id)
            travaux[id]
        }
        if (job != null) job.cancel() else {
            synchronized(verrou) { pauses.remove(id) }
            modifier(id) { if (it.etat == EtatTache.ATTENTE) it.copy(etat = EtatTache.PAUSE, detail = "En pause") else it }
        }
    }

    fun reprendre(id: String) {
        oublierEssais(id)
        modifier(id) { it.copy(etat = EtatTache.ATTENTE, detail = "En attente") }
        ServiceTelechargement.demarrer(appli)
        planifier()
    }

    /** Il manque des pages : garder celles qui ont été obtenues et publier le chapitre ainsi. */
    fun conserverIncomplet(id: String) {
        oublierEssais(id)
        modifier(id) { it.copy(accepterIncomplet = true, etat = EtatTache.ATTENTE, detail = "Conservation des pages obtenues") }
        ServiceTelechargement.demarrer(appli)
        planifier()
    }

    fun annuler(id: String) {
        oublierEssais(id)
        val job = synchronized(verrou) {
            annulations.add(id)
            travaux[id]
        }
        synchronized(verrou) {
            _taches.value = _taches.value.filter { it.id != id }
            sauver()
        }
        if (job != null) job.cancel() else {
            synchronized(verrou) { annulations.remove(id) }
            Depot.effacerEnCours(id)
        }
    }

    fun toutReprendre() {
        tentatives.clear()
        pasAvant.clear()
        echecsReseau.clear()
        synchronized(verrou) {
            _taches.value = _taches.value.map {
                if (it.etat == EtatTache.PAUSE || it.etat == EtatTache.ECHEC) it.copy(etat = EtatTache.ATTENTE, detail = "En attente") else it
            }
            sauver()
        }
        ServiceTelechargement.demarrer(appli)
        planifier()
    }

    val actives: Int get() = _taches.value.count { it.etat == EtatTache.EN_COURS || it.etat == EtatTache.ATTENTE }
}

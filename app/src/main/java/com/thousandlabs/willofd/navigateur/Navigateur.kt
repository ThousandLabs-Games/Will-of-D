package com.thousandlabs.willofd.navigateur

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.thousandlabs.willofd.donnees.Carnet
import com.thousandlabs.willofd.donnees.Reglages
import com.thousandlabs.willofd.protection.Bloqueur
import com.thousandlabs.willofd.protection.Confidentialite
import com.thousandlabs.willofd.telechargement.Detection
import com.thousandlabs.willofd.telechargement.GenreMedia
import com.thousandlabs.willofd.telechargement.MediaDetecte
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

/** Moteurs de recherche respectueux de la vie privée. */
val MOTEURS = listOf(
    "DuckDuckGo" to "https://duckduckgo.com/?q=",
    "Brave Search" to "https://search.brave.com/search?q=",
    "Startpage" to "https://www.startpage.com/do/search?q=",
    "Qwant" to "https://www.qwant.com/?q=",
    "Google" to "https://www.google.com/search?q="
)

/** Un onglet. Une adresse vide correspond à la page d'accueil de Will of D. */
class Onglet(val id: Long, adresse: String, val prive: Boolean = false) {
    var url by mutableStateOf(adresse)
    var titre by mutableStateOf("")
    var progression by mutableIntStateOf(100)
    var bloques by mutableIntStateOf(0)
    var ordinateur by mutableStateOf(Reglages.modeOrdinateur)
    var peutReculer by mutableStateOf(false)
    var peutAvancer by mutableStateOf(false)
    var icone by mutableStateOf<ImageBitmap?>(null)
    var apercu by mutableStateOf<ImageBitmap?>(null)
    var drm by mutableStateOf(false)
    var fluxLecteur by mutableStateOf(false)
    var dernierUsage by mutableLongStateOf(System.currentTimeMillis())
    /** Boîtes de dialogue ouvertes par la page actuelle (limitées). */
    @Volatile var dialogues = 0
    val medias = mutableStateListOf<MediaDetecte>()
    /** Domaines autorisés à la main après une redirection bloquée. */
    val autorises = HashSet<String>()
    /** Onglet ouvert à la demande de Rio Poneglyph : élément à remplacer par le prochain téléchargement. */
    var remplacement by mutableStateOf<Remplacement?>(null)

    @Volatile var pageUrl: String? = adresse.ifBlank { null }
    internal val compteur = AtomicInteger(0)
    internal var vue: WebView? = null
    internal var script: ScriptHandler? = null
    internal var configScript: String = ""

    val estAccueil: Boolean get() = url.isBlank()
    val hote: String get() = runCatching { Uri.parse(url).host?.removePrefix("www.") ?: "" }.getOrDefault("")
}

/** Indication discrète affichée en bas de l'écran (élément bloqué, redirection refusée…). */
data class Evenement(
    val texte: String,
    val action: String? = null,
    val faire: (() -> Unit)? = null,
    val id: Long = System.nanoTime()
)

class PleinEcran(val vue: View, val rappel: WebChromeClient.CustomViewCallback)

/** Une planche : son adresse principale et toutes ses autres versions connues (la plus grande sera gardée). */
data class ImagePage(
    val url: String, val largeur: Int, val hauteur: Int, val versions: List<String> = emptyList(),
    /** Place de la planche sur la page du site (pixels CSS), pour le mode « Comme sur le site » de Rio Poneglyph. */
    val x: Int = 0, val y: Int = 0, val largeurAffichee: Int = 0, val hauteurAffichee: Int = 0,
    val visible: Boolean = true, val fond: String = ""
)
data class ResultatPages(
    val titre: String, val url: String, val images: List<ImagePage>, val ignorees: Int,
    /** Présentation des planches sur le site (JSON), alignée sur [images] ; vide si inconnue. */
    val miseEnPage: String = ""
)

/** Réception des images récupérées depuis la page elle-même (repli face aux sites qui bloquent). */
interface RecepteurExtraction {
    fun image(index: Int, octets: ByteArray, mime: String)
    fun echec(index: Int)
    fun fini()
}

/**
 * Moteur de page. Dans un onglet privé, les champs des sites (formulaires, recherches) demandent eux aussi
 * au clavier de ne rien apprendre ni retenir.
 */
@SuppressLint("ViewConstructor")
class VueWeb(context: Context, private val prive: Boolean) : WebView(context) {
    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs)
        if (prive) outAttrs.imeOptions = outAttrs.imeOptions or androidx.core.view.inputmethod.EditorInfoCompat.IME_FLAG_NO_PERSONALIZED_LEARNING
        return ic
    }
}

object Navigateur {
    val onglets = mutableStateListOf<Onglet>()
    var courant by mutableIntStateOf(0)
    var evenement by mutableStateOf<Evenement?>(null)
    var pleinEcran by mutableStateOf<PleinEcran?>(null)
    var selection by mutableStateOf(false)
    var choix by mutableStateOf<Triple<String, String, Int>?>(null)
    /** Demande d'ouverture du panneau de téléchargement (lien de téléchargement direct reçu du site). */
    var propositionDirecte by mutableStateOf<MediaDetecte?>(null)

    private const val PROFIL_PRIVE = "prive"
    private val principal = Handler(Looper.getMainLooper())
    private var prochainId = 1L
    private var restaure = false
    private val extractions = HashMap<String, RecepteurExtraction>()
    private val jetonsExtraction = HashMap<String, String>()
    /** Cookies de l'espace privé (null quand aucun onglet privé n'est ouvert) : utilisés pour ses téléchargements. */
    @Volatile var cookiesPrives: android.webkit.CookieManager? = null
        private set

    val onglet: Onglet
        get() {
            if (!restaure) restaurer()
            if (onglets.isEmpty()) onglets.add(Onglet(prochainId++, ""))
            return onglets[courant.coerceIn(0, onglets.lastIndex)]
        }

    fun parId(id: Long): Onglet? = onglets.firstOrNull { it.id == id }

    fun signaler(texte: String, action: String? = null, faire: (() -> Unit)? = null) {
        principal.post { evenement = Evenement(texte, action, faire) }
    }

    // ---------------------------------------------------------------- Onglets

    fun restaurer() {
        if (restaure) return
        restaure = true
        Reglages.listeChiffree("onglets").forEach { onglets.add(Onglet(prochainId++, it)) }
        if (onglets.isEmpty()) onglets.add(Onglet(prochainId++, ""))
        courant = Reglages.entier("onglet_courant", 0).coerceIn(0, onglets.lastIndex)
    }

    fun enregistrer() {
        val gardes = onglets.filter { !it.prive }
        Reglages.ecrireListeChiffree("onglets", gardes.map { it.url })
        Reglages.ecrire("onglet_courant", gardes.indexOf(onglets.getOrNull(courant)).coerceAtLeast(0))
    }

    fun nouvelOnglet(url: String = "", prive: Boolean = false, selectionner: Boolean = true): Onglet {
        restaurer()
        val o = Onglet(prochainId++, url, prive)
        onglets.add(o)
        if (selectionner) choisir(onglets.lastIndex)
        enregistrer()
        return o
    }

    fun choisir(i: Int) {
        courant = i.coerceIn(0, onglets.lastIndex)
        onglet.dernierUsage = System.currentTimeMillis()
        liberer()
        enregistrer()
    }

    fun fermer(o: Onglet) {
        val i = onglets.indexOf(o)
        if (i < 0) return
        detruire(o)
        onglets.removeAt(i)
        if (onglets.isEmpty()) onglets.add(Onglet(prochainId++, ""))
        if (courant >= i) courant = (courant - 1).coerceAtLeast(0)
        courant = courant.coerceIn(0, onglets.lastIndex)
        if (o.prive && onglets.none { it.prive }) oublierPrive()
        enregistrer()
    }

    fun fermerTout() {
        onglets.toList().forEach { detruire(it) }
        val prive = onglets.any { it.prive }
        onglets.clear()
        onglets.add(Onglet(prochainId++, ""))
        courant = 0
        if (prive) oublierPrive()
        enregistrer()
    }

    @Volatile private var privePurge = false

    /** Au premier onglet ouvert : un profil privé resté d'une fermeture brutale est effacé. */
    private fun purgerPriveAuDemarrage() {
        if (privePurge) return
        privePurge = true
        oublierPrive()
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
                proteger(androidx.webkit.ServiceWorkerControllerCompat.getInstance())
            }
        }
    }

    /**
     * Les « service workers » (scripts d'arrière-plan des sites) passent par un autre chemin que les pages :
     * sans ce contrôle, ils échapperaient au bloqueur et à HTTPS uniquement.
     */
    private fun proteger(sw: androidx.webkit.ServiceWorkerControllerCompat) {
        runCatching {
            sw.serviceWorkerWebSettings.apply {
                allowFileAccess = false
                allowContentAccess = false
            }
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) return
        sw.setServiceWorkerClient(object : androidx.webkit.ServiceWorkerClientCompat() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? = filtrerServiceWorker(request)
        })
    }

    /** Même contrôle pour l'espace privé, dont le moteur fournit sa propre version de l'outil. */
    private fun proteger(sw: android.webkit.ServiceWorkerController) {
        runCatching {
            sw.serviceWorkerWebSettings.apply {
                allowFileAccess = false
                allowContentAccess = false
            }
        }
        sw.setServiceWorkerClient(object : android.webkit.ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? = filtrerServiceWorker(request)
        })
    }

    private fun filtrerServiceWorker(request: WebResourceRequest): WebResourceResponse? {
        val u = request.url.toString()
        if (Reglages.httpsSeulement && u.startsWith("http://") && !Confidentialite.estLocal(request.url.host)) {
            return Bloqueur.emptyResponse()
        }
        val page = request.requestHeaders["Referer"] ?: request.requestHeaders["referer"]
        return if (Bloqueur.shouldBlock(u, page)) Bloqueur.emptyResponse() else null
    }

    private fun oublierPrive() {
        cookiesPrives = null
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().deleteProfile(PROFIL_PRIVE)
            }
        }
    }

    private fun detruire(o: Onglet) {
        o.script = null
        o.vue?.let { v ->
            runCatching { v.stopLoading(); v.loadUrl("about:blank"); v.destroy() }
        }
        o.vue = null
    }

    /** Au-delà de 5 onglets en mémoire, les plus anciens sont libérés (rechargés quand on y revient). */
    private fun liberer() {
        val actifs = onglets.filter { it.vue != null && it !== onglet }.sortedBy { it.dernierUsage }
        if (actifs.size <= 4) return
        actifs.take(actifs.size - 4).forEach { o ->
            capturer(o)
            detruire(o)
        }
    }

    fun capturer(o: Onglet) {
        val v = o.vue ?: return
        if (v.width <= 0 || v.height <= 0) return
        runCatching {
            val l = 360
            val h = (l * v.height / v.width.toFloat()).toInt().coerceAtLeast(1)
            val b = Bitmap.createBitmap(l, h, Bitmap.Config.RGB_565)
            val c = android.graphics.Canvas(b)
            c.scale(l / v.width.toFloat(), l / v.width.toFloat())
            v.draw(c)
            o.apercu = b.asImageBitmap()
        }
    }

    // ---------------------------------------------------------------- Adresses

    private val DOMAINE = Regex("^[\\w-]+(\\.[\\w-]+)+(:\\d+)?(/.*)?$")

    /** Ce qui est saisi dans la barre d'adresse : une adresse, ou une recherche. */
    fun versUrl(saisie: String): String? {
        val t = saisie.trim()
        if (t.isEmpty()) return null
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            DOMAINE.matches(t) && !t.contains(' ') -> "https://$t"
            else -> MOTEURS.getOrElse(Reglages.moteur) { MOTEURS[0] }.second + URLEncoder.encode(t, "UTF-8")
        }
        return Confidentialite.securiser(Confidentialite.nettoyer(url))
    }

    fun ouvrir(saisie: String) {
        val url = versUrl(saisie) ?: return
        val o = onglet
        o.url = url
        o.vue?.let { charger(o, it, url) }
    }

    fun charger(o: Onglet, v: WebView, url: String) {
        val agent = Confidentialite.agent(o.ordinateur)
        if (v.settings.userAgentString != agent) v.settings.userAgentString = agent
        rafraichirScript(o, v)
        v.loadUrl(url, Confidentialite.entetes())
    }

    fun accueil() {
        val o = onglet
        o.url = ""
        o.titre = ""
        o.medias.clear()
        enregistrer()
    }

    fun modeOrdinateur(o: Onglet, actif: Boolean) {
        o.ordinateur = actif
        val v = o.vue ?: return
        v.settings.userAgentString = Confidentialite.agent(actif)
        v.settings.useWideViewPort = true
        if (!o.estAccueil) v.reload()
    }

    fun recharger(o: Onglet) {
        val v = o.vue ?: return
        rafraichirScript(o, v)
        v.reload()
    }

    /** Le garde suit les réglages : il est réenregistré dès que ceux-ci ont changé. */
    private fun rafraichirScript(o: Onglet, v: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val cfg = Scripts.configGarde()
        if (o.script != null && cfg == o.configScript) return
        runCatching { o.script?.remove() }
        o.script = runCatching { WebViewCompat.addDocumentStartJavaScript(v, Scripts.garde(), setOf("*")) }.getOrNull()
        o.configScript = cfg
    }

    // ---------------------------------------------------------------- Outils de page

    /** Jeton de la sélection en cours : seul le script de sélection lancé par l'utilisateur peut proposer un élément. */
    @Volatile private var jetonSelection: String? = null

    fun demarrerSelection() {
        selection = true
        choix = null
        val j = Scripts.nouveauJeton()
        jetonSelection = j
        onglet.vue?.evaluateJavascript(Scripts.selecteur(j), null)
    }

    fun arreterSelection() {
        selection = false
        choix = null
        jetonSelection = null
        onglet.vue?.evaluateJavascript(Scripts.selection("stop()"), null)
    }

    fun elargirSelection() {
        onglet.vue?.evaluateJavascript(Scripts.selection("parent()"), null)
    }

    fun masquerChoix() {
        val c = choix ?: return
        if (c.third > 6) {
            signaler("${c.third} éléments semblables : touchez « Élargir » pour choisir l'encart entier.")
            return
        }
        val hote = Bloqueur.host(onglet.url) ?: return
        Bloqueur.UserHiding.add(hote, c.first)
        onglet.vue?.evaluateJavascript(Scripts.selection("hide(" + JSONObject.quote(c.first) + ")"), null)
        choix = null
        signaler("Élément masqué sur tout le site.")
    }

    private fun appliquerMasquage(v: WebView, url: String?) {
        val css = Bloqueur.cosmeticCss(url)
        if (css.isNotEmpty()) v.evaluateJavascript(Scripts.cssMasquage(css), null)
    }

    /** Recherche des planches d'un chapitre dans la page affichée. */
    fun analyserPages(o: Onglet, resultat: (ResultatPages?) -> Unit) {
        val v = o.vue ?: return resultat(null)
        v.evaluateJavascript(Scripts.SCAN_PAGES) { brut ->
            resultat(runCatching { lireAnalyse(JSONArray("[$brut]").getString(0)) }.getOrNull())
        }
    }

    private fun lireAnalyse(texte: String): ResultatPages {
        val o = JSONObject(texte)
        val a = o.getJSONArray("images")
        // Plafond : une page piégée ne peut pas fabriquer une file de téléchargement démesurée.
        val toutes = List(minOf(a.length(), 2000)) { i ->
            val x = a.getJSONObject(i)
            val v = x.optJSONArray("v")
            // Seules des adresses web sont retenues, au plus 12 versions par planche.
            val versions = if (v == null) emptyList() else List(minOf(v.length(), 12)) { k -> v.optString(k) }
                .filter { it.startsWith("https://") || it.startsWith("http://") }
            Triple(
                ImagePage(
                    x.getString("u"), x.optInt("w"), x.optInt("h"), versions,
                    x = x.optInt("x"), y = x.optInt("y"), largeurAffichee = x.optInt("dw"), hauteurAffichee = x.optInt("dh"),
                    visible = x.optBoolean("vis", true), fond = x.optString("f").take(9)
                ),
                x.optInt("dw"), x.optBoolean("p")
            )
        }
        val petites = Reglages.petitesImages
        val candidates = toutes.filter { (img, dw, paresseuse) ->
            val ext = img.url.substringBefore('?').substringAfterLast('.', "").lowercase()
            if (ext == "svg" || ext == "ico") return@filter false
            when {
                petites -> true
                img.largeur > 0 -> img.largeur >= 300 && img.hauteur >= 250
                else -> paresseuse || dw >= 200
            }
        }
        // Les planches d'un chapitre ont des largeurs proches : les vignettes et bannières à part sont écartées.
        val largeurs = candidates.map { it.first.largeur }.filter { it > 0 }.sorted()
        val gardees = if (largeurs.size >= 3 && !petites) {
            val mediane = largeurs[largeurs.size / 2]
            candidates.filter { it.first.largeur == 0 || it.first.largeur >= mediane * 0.55 }
        } else candidates
        val images = gardees.map { it.first }
        return ResultatPages(
            titre = o.optString("titre"),
            url = o.optString("url"),
            images = images,
            ignorees = toutes.size - gardees.size,
            miseEnPage = runCatching { miseEnPage(images, o.optInt("lp"), o.optString("fond").take(9)) }.getOrDefault("")
        )
    }

    private val COULEUR = Regex("^#[0-9a-fA-F]{6}$")

    /**
     * Présentation des planches telle qu'affichée sur le site : part de la largeur de page, décalage, espace entre
     * deux planches (plafonné : un grand vide trahit une publicité retirée), couleur de fond, défilement continu ou non.
     */
    private fun miseEnPage(images: List<ImagePage>, largeurPage: Int, fondPage: String): String {
        if (largeurPage <= 0 || images.isEmpty()) return ""
        val lp = largeurPage.toDouble()
        val visibles = images.filter { it.visible && it.largeurAffichee > 0 }
        val continu = visibles.size >= 2
        val fond = images.map { it.fond }.filter { COULEUR.matches(it) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: fondPage.takeIf { COULEUR.matches(it) } ?: "#000000"
        fun arrondi(v: Double) = Math.round(v * 10000) / 10000.0
        val planches = JSONArray()
        var precedente: ImagePage? = null
        for (img in images) {
            if (!img.visible || img.largeurAffichee <= 0) {
                planches.put(JSONObject().put("l", 1.0).put("d", 0.0).put("e", 0.0))
                continue
            }
            val l = (img.largeurAffichee / lp).coerceIn(0.1, 1.0)
            val d = (img.x / lp).coerceIn(0.0, 1.0 - l)
            val p = precedente
            val e = if (!continu || p == null) 0.0 else ((img.y - (p.y + p.hauteurAffichee)) / lp).coerceIn(0.0, 0.15)
            planches.put(JSONObject().put("l", arrondi(l)).put("d", arrondi(d)).put("e", arrondi(e)))
            precedente = img
        }
        return JSONObject()
            .put("version", 1)
            .put("continu", continu)
            .put("fond", fond.lowercase())
            .put("largeur_page", largeurPage)
            .put("planches", planches)
            .toString()
    }

    fun contourner(o: Onglet, fini: () -> Unit) {
        val v = o.vue ?: return fini()
        v.evaluateJavascript(Scripts.CONTOURNEMENT) { fini() }
    }

    /** Lance l'extraction des images depuis la page ; renvoie faux si l'onglet n'est plus disponible. */
    fun extraireDansLaPage(ongletId: Long, pageUrl: String, tache: String, urls: List<List<String>>, recepteur: RecepteurExtraction): Boolean {
        val o = parId(ongletId) ?: return false
        val v = o.vue ?: return false
        if (o.pageUrl?.substringBefore('#') != pageUrl.substringBefore('#')) return false
        val jeton = Scripts.nouveauJeton()
        synchronized(extractions) { extractions[tache] = recepteur; jetonsExtraction[tache] = jeton }
        principal.post {
            // Neutralisation ciblée des scripts qui bloquent l'enregistrement, puis récupération.
            if (Reglages.contournement) v.evaluateJavascript(Scripts.CONTOURNEMENT, null)
            v.evaluateJavascript(Scripts.extraction(tache, urls, jeton), null)
        }
        return true
    }

    fun oublierExtraction(tache: String) { synchronized(extractions) { extractions.remove(tache); jetonsExtraction.remove(tache) } }

    /** Récepteur d'une extraction, seulement si l'appel présente le jeton propre à cette extraction. */
    private fun recepteur(tache: String, jeton: String?): RecepteurExtraction? {
        synchronized(extractions) {
            val attendu = jetonsExtraction[tache] ?: return null
            if (!egal(jeton, attendu)) return null
            return extractions[tache]
        }
    }

    private fun egal(a: String?, b: String?): Boolean =
        a != null && b != null && java.security.MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    // ---------------------------------------------------------------- Moteur de page

    private fun base(h: String?): String = if (h == null) "" else Bloqueur.baseDomain(h.lowercase())

    private fun ajouterMedia(o: Onglet, m: MediaDetecte) {
        principal.post {
            val i = o.medias.indexOfFirst { it.url.substringBefore('?') == m.url.substringBefore('?') && it.genre == m.genre }
            if (i >= 0) {
                // Même fichier déjà repéré : on garde seulement la hauteur annoncée par le lecteur si on ne la connaissait pas.
                if (o.medias[i].hauteur == 0 && m.hauteur > 0) o.medias[i] = o.medias[i].copy(hauteur = m.hauteur)
                return@post
            }
            o.medias.add(0, m)
            while (o.medias.size > 30) o.medias.removeAt(o.medias.lastIndex)
        }
    }

    /**
     * Pont avec les pages : signalements uniquement. Chaque appel doit présenter le jeton secret de la session ;
     * un appel sans jeton (site qui tenterait de se faire passer pour Will of D) est ignoré.
     */
    private class Pont(private val o: Onglet) {
        private fun valide(jeton: String?): Boolean =
            jeton != null && java.security.MessageDigest.isEqual(jeton.toByteArray(), Scripts.jeton.toByteArray())

        @JavascriptInterface
        fun signaler(jeton: String?, type: String, detail: String) {
            if (!valide(jeton)) return
            when (type) {
                "fenetre" -> {
                    o.compteur.incrementAndGet()
                    val h = runCatching { Uri.parse(detail).host }.getOrNull()
                    if (o === Navigateur.onglet) Navigateur.signaler(if (h.isNullOrBlank()) "Fenêtre surgissante bloquée" else "Fenêtre surgissante bloquée : $h")
                }
                "calque" -> {
                    o.compteur.incrementAndGet()
                    if (o === Navigateur.onglet) Navigateur.signaler("Calque publicitaire invisible retiré. Touchez à nouveau pour continuer.")
                }
                "drm" -> Navigateur.principal.post { o.drm = true }
            }
        }

        @JavascriptInterface
        fun media(jeton: String?, url: String, type: String, origine: String, titre: String) {
            if (!valide(jeton)) return
            if (type == "flux" || url.isBlank()) {
                Navigateur.principal.post { o.fluxLecteur = true }
                return
            }
            if (!url.startsWith("https://") && !url.startsWith("http://")) return
            // « hls » : liste de lecture reconnue à son contenu (adresse sans « .m3u8 ») ; « element:720 » : source étiquetée par le lecteur.
            val hauteur = type.substringAfter("element:", "").toIntOrNull()?.takeIf { it in 100..4320 } ?: 0
            val genre = if (type == "hls") GenreMedia.HLS else Detection.classer(url) ?: GenreMedia.DIRECT
            Navigateur.ajouterMedia(o, MediaDetecte(url, genre, origine, "", titre.ifBlank { o.titre }, hauteur = hauteur))
        }

        @JavascriptInterface
        fun choisi(jeton: String?, selecteur: String, texte: String, nombre: Int) {
            if (!Navigateur.egal(jeton, Navigateur.jetonSelection) || selecteur.length > 500 || selecteur.contains('{') || selecteur.contains('}')) return
            Navigateur.principal.post { if (o === Navigateur.onglet) Navigateur.choix = Triple(selecteur, texte, nombre) }
        }

        @JavascriptInterface
        fun image(jeton: String?, tache: String, index: Int, base64: String, mime: String) {
            val r = Navigateur.recepteur(tache, jeton) ?: return
            val octets = runCatching { android.util.Base64.decode(base64, android.util.Base64.DEFAULT) }.getOrNull()
            if (octets == null || octets.isEmpty()) r.echec(index) else r.image(index, octets, mime)
        }

        @JavascriptInterface
        fun imageEchec(jeton: String?, tache: String, index: Int) { Navigateur.recepteur(tache, jeton)?.echec(index) }

        @JavascriptInterface
        fun extractionFinie(jeton: String?, tache: String) { Navigateur.recepteur(tache, jeton)?.fini() }

        /** Connexion WebSocket demandée par la page : refusée vers les publicités et pisteurs connus. */
        @JavascriptInterface
        fun socket(jeton: String?, url: String): Boolean {
            if (!valide(jeton)) return false
            val http = url.replaceFirst(Regex("^wss://", RegexOption.IGNORE_CASE), "https://")
                .replaceFirst(Regex("^ws://", RegexOption.IGNORE_CASE), "http://")
            if (Bloqueur.shouldBlock(http, o.pageUrl)) {
                o.compteur.incrementAndGet()
                return false
            }
            return true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun vue(o: Onglet, context: Context): WebView {
        o.vue?.let { return it }
        purgerPriveAuDemarrage()
        val w = VueWeb(context, o.prive)
        if (o.prive) runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val profil = ProfileStore.getInstance().getOrCreateProfile(PROFIL_PRIVE)
                cookiesPrives = profil.cookieManager
                proteger(profil.serviceWorkerController)
                WebViewCompat.setProfile(w, PROFIL_PRIVE)
            }
        }
        Confidentialite.configurer(w, o.prive, o.ordinateur)
        w.addJavascriptInterface(Pont(o), Scripts.pont)
        rafraichirScript(o, w)

        w.setDownloadListener { url, _, disposition, mime, taille ->
            val nom = URLUtil.guessFileName(url, disposition, mime)
            if (Detection.estVideoMime(mime) || Detection.classer(url) != null || nom.substringAfterLast('.').lowercase() in setOf("mp4", "mkv", "webm", "m4v", "mov", "avi")) {
                val m = MediaDetecte(
                    url = url,
                    genre = Detection.classer(url) ?: GenreMedia.DIRECT,
                    referer = o.pageUrl ?: url,
                    origine = o.pageUrl ?: "",
                    titrePage = o.titre,
                    nomFichier = nom,
                    taille = taille
                )
                ajouterMedia(o, m)
                principal.post { propositionDirecte = m }
            } else {
                signaler("Fichier non pris en charge ($nom) : Will of D télécharge les vidéos et les pages.")
            }
        }

        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { o.progression = p }
            override fun onReceivedTitle(view: WebView, title: String?) { if (!title.isNullOrBlank()) o.titre = title }
            override fun onReceivedIcon(view: WebView, icon: Bitmap?) { if (icon != null) o.icone = icon.asImageBitmap() }

            override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
                pleinEcran?.rappel?.onCustomViewHidden()
                pleinEcran = PleinEcran(view, callback)
            }

            override fun onHideCustomView() { pleinEcran = null }

            // Boîtes de dialogue des sites : au-delà de 3 par page, les suivantes sont refusées (plus de piège en boucle),
            // et une page ne peut jamais empêcher de la quitter.
            private fun tropDeDialogues(): Boolean {
                if (++o.dialogues <= 3) return false
                if (o.dialogues == 4 && o === onglet) signaler("Boîtes de dialogue de ce site bloquées")
                return true
            }

            override fun onJsAlert(view: WebView, url: String?, message: String?, result: android.webkit.JsResult): Boolean {
                if (!tropDeDialogues()) return false
                result.cancel(); return true
            }

            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: android.webkit.JsResult): Boolean {
                if (!tropDeDialogues()) return false
                result.cancel(); return true
            }

            override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: android.webkit.JsPromptResult): Boolean {
                if (!tropDeDialogues()) return false
                result.cancel(); return true
            }

            override fun onJsBeforeUnload(view: WebView, url: String?, message: String?, result: android.webkit.JsResult): Boolean {
                result.confirm(); return true
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
                callback?.invoke(origin, false, false)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (request.resources.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) principal.post { o.drm = true }
                request.deny()
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                // Fenêtre d'essai sans JavaScript, sans cookies du profil normal et sans aucun accès au réseau :
                // l'adresse demandée est lue avant le moindre échange avec le site.
                val temporaire = WebView(view.context)
                if (o.prive) runCatching {
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) WebViewCompat.setProfile(temporaire, PROFIL_PRIVE)
                }
                temporaire.settings.javaScriptEnabled = false
                temporaire.settings.allowFileAccess = false
                temporaire.settings.allowContentAccess = false
                val decide = java.util.concurrent.atomic.AtomicBoolean(false)
                fun decider(cible: String?) {
                    if (!decide.compareAndSet(false, true)) return
                    principal.post { runCatching { temporaire.stopLoading(); temporaire.destroy() } }
                    val url = cible ?: return
                    if (!url.startsWith("http")) {
                        o.compteur.incrementAndGet()
                        signaler("Fenêtre surgissante bloquée")
                        return
                    }
                    val h = Uri.parse(url).host
                    val meme = base(h) == base(Uri.parse(o.pageUrl ?: "").host)
                    when {
                        !Reglages.bloquerFenetres -> principal.post { nouvelOnglet(url, o.prive) }
                        Bloqueur.domaineBloque(url) -> {
                            o.compteur.incrementAndGet()
                            signaler("Fenêtre publicitaire bloquée : $h")
                        }
                        isUserGesture && meme -> principal.post { nouvelOnglet(url, o.prive) }
                        isUserGesture -> signaler("Nouvelle fenêtre bloquée : $h", "Ouvrir") { nouvelOnglet(url, o.prive) }
                        else -> {
                            o.compteur.incrementAndGet()
                            signaler("Fenêtre surgissante bloquée : $h")
                        }
                    }
                }
                temporaire.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        decider(r.url.toString()); return true
                    }
                    override fun onPageStarted(v: WebView, u: String?, f: Bitmap?) {
                        if (u != null && u != "about:blank") decider(u)
                    }
                    override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                        if (r.isForMainFrame) decider(r.url.toString())
                        return Bloqueur.emptyResponse()
                    }
                }
                transport.webView = temporaire
                resultMsg.sendToTarget()
                principal.postDelayed({ if (!decide.get()) decider(null) }, 4000)
                return true
            }
        }

        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url.toString()
                val schema = request.url.scheme?.lowercase() ?: ""
                val web = schema == "http" || schema == "https"
                if (!request.isForMainFrame) {
                    // Cadres (lecteurs intégrés) : libres, sauf l'ouverture d'autres applications.
                    return !web && schema !in setOf("about", "data", "blob", "javascript")
                }
                if (!web) {
                    if (schema == "about" || schema == "javascript") return false
                    if (Reglages.bloquerApplis) {
                        o.compteur.incrementAndGet()
                        signaler("Ouverture d'une autre application bloquée")
                    } else runCatching {
                        val i = Intent.parseUri(u, Intent.URI_INTENT_SCHEME).addCategory(Intent.CATEGORY_BROWSABLE)
                        i.component = null
                        i.selector = null
                        view.context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    return true
                }
                val hoteActuel = Uri.parse(o.pageUrl ?: "").host
                val hoteCible = request.url.host
                val externe = hoteActuel != null && base(hoteCible) != base(hoteActuel)
                if (externe && Reglages.bloquerRedirections) {
                    if (Bloqueur.domaineBloque(u)) {
                        o.compteur.incrementAndGet()
                        signaler("Redirection publicitaire bloquée : $hoteCible")
                        return true
                    }
                    // Sans geste de l'utilisateur, un changement de site est une redirection non sollicitée.
                    if (!request.hasGesture() && !request.isRedirect && base(hoteCible) !in o.autorises) {
                        o.compteur.incrementAndGet()
                        signaler("Redirection bloquée vers $hoteCible", "Autoriser") {
                            o.autorises.add(base(hoteCible))
                            o.vue?.let { charger(o, it, u) }
                        }
                        return true
                    }
                }
                val propre = Confidentialite.securiser(Confidentialite.nettoyer(u))
                if (propre != u) {
                    charger(o, view, propre)
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.isForMainFrame) return null
                val u = request.url.toString()
                // HTTPS uniquement : aucun élément non chiffré n'est chargé, même dans les cadres.
                if (Reglages.httpsSeulement && u.startsWith("http://") && !Confidentialite.estLocal(request.url.host)) {
                    o.compteur.incrementAndGet()
                    return Bloqueur.emptyResponse()
                }
                Detection.classer(u)?.let { genre ->
                    val referer = request.requestHeaders["Referer"] ?: request.requestHeaders["referer"] ?: o.pageUrl ?: ""
                    val origine = request.requestHeaders["Origin"] ?: request.requestHeaders["origin"] ?: ""
                    ajouterMedia(o, MediaDetecte(u, genre, referer, origine, o.titre))
                }
                if (Bloqueur.shouldBlock(u, o.pageUrl)) {
                    val n = o.compteur.incrementAndGet()
                    if (n % 5 == 1) principal.post { o.bloques = o.compteur.get() }
                    return Bloqueur.emptyResponse()
                }
                return null
            }

            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                o.pageUrl = u
                // La barre d'adresse n'affiche une adresse qu'une fois la page réellement chargée (onPageCommitVisible,
                // doUpdateVisitedHistory) : une navigation lancée puis avortée ne peut pas faire croire à un autre site.
                o.dialogues = 0
                o.compteur.set(0)
                o.bloques = 0
                o.drm = false
                o.fluxLecteur = false
                o.medias.clear()
                if (o === onglet) { selection = false; choix = null }
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    view.evaluateJavascript(Scripts.garde(), null)
                }
            }

            override fun onPageCommitVisible(view: WebView, u: String?) {
                if (u != null && u.startsWith("http")) o.url = u
                appliquerMasquage(view, u)
            }

            override fun doUpdateVisitedHistory(view: WebView, u: String?, isReload: Boolean) {
                o.peutReculer = view.canGoBack()
                o.peutAvancer = view.canGoForward()
                if (u != null && u.startsWith("http")) { o.url = u; o.pageUrl = u }
            }

            override fun onPageFinished(view: WebView, u: String?) {
                o.bloques = o.compteur.get()
                o.peutReculer = view.canGoBack()
                o.peutAvancer = view.canGoForward()
                appliquerMasquage(view, u)
                if (u == null || !u.startsWith("http")) return
                if (!o.prive) {
                    Carnet.ajouterHistorique(view.title.orEmpty(), u)
                    enregistrer()
                }
                Bloqueur.enregistrerCompteur()
                view.postDelayed({ if (o === onglet) capturer(o) }, 1200)
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                signaler("Connexion non sécurisée refusée : certificat du site invalide.")
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Le moteur de la page s'est arrêté : l'onglet est recréé au lieu de fermer l'application.
                if (o.vue === view) {
                    o.vue = null
                    o.script = null
                }
                runCatching { view.destroy() }
                principal.post {
                    val i = onglets.indexOf(o)
                    if (i >= 0) {
                        onglets[i] = Onglet(prochainId++, o.url, o.prive)
                        signaler("La page a été rechargée après un incident du moteur de navigation.")
                    }
                }
                return true
            }
        }

        o.vue = w
        if (!o.estAccueil) charger(o, w, o.url)
        return w
    }

    fun partager(context: Context) {
        val u = onglet.url
        if (u.isBlank()) return
        context.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), "Partager")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

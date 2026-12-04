package com.thousandlabs.willofd.telechargement

import android.graphics.BitmapFactory
import com.thousandlabs.willofd.depot.Depot
import com.thousandlabs.willofd.donnees.Reglages
import com.thousandlabs.willofd.navigateur.Navigateur
import com.thousandlabs.willofd.navigateur.RecepteurExtraction
import com.thousandlabs.willofd.protection.Confidentialite
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/** Il manque des pages : l'utilisateur peut réessayer ou garder celles qui ont été obtenues. */
class PagesManquantes(val nb: Int, val total: Int) : RefusSite(
    "$nb page(s) sur $total n'ont pas pu être récupérées. Réessayez, ou conservez les ${total - nb} pages obtenues."
)

/** Résultat d'un chapitre : fichiers publiés et nombre de planches que le site ne propose qu'en basse définition. */
class Planches(val noms: List<String>, val basseDefinition: Int, val miseEnPage: String = "")

/**
 * Téléchargement des planches d'un chapitre au format Rio Poneglyph
 * (images numérotées + poneglyph.json), avec repli progressif face aux sites qui bloquent.
 */
object MoteurPages {

    /** Extension déduite du contenu réel ; null si ce n'est pas une image. */
    fun extensionImage(o: ByteArray): String? {
        if (o.size < 12) return null
        fun b(i: Int) = o[i].toInt() and 0xFF
        return when {
            b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF -> "jpg"
            b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47 -> "png"
            b(0) == 0x47 && b(1) == 0x49 && b(2) == 0x46 -> "gif"
            b(0) == 0x52 && b(1) == 0x49 && b(2) == 0x46 && b(3) == 0x46 && b(8) == 0x57 && b(9) == 0x45 && b(10) == 0x42 && b(11) == 0x50 -> "webp"
            String(o, 4, 8, Charsets.ISO_8859_1).let { it == "ftypavif" || it == "ftypavis" } -> "avif"
            String(o, 4, 8, Charsets.ISO_8859_1).let { it.startsWith("ftyphei") || it.startsWith("ftypmif") } -> "heic"
            b(0) == 0x42 && b(1) == 0x4D -> "bmp"
            else -> null
        }
    }

    private fun largeur(n: Int) = maxOf(3, n.toString().length)

    /** Paramètres d'adresse qui servent aux sites à réduire ou recompresser une image. */
    private val PARAMS_REDUCTION = setOf(
        "w", "width", "h", "height", "resize", "fit", "quality", "size", "sz", "dpr", "scale", "imwidth", "imheight", "maxwidth", "maxheight"
    )
    /** Paramètres d'adresse signée : y toucher rendrait l'adresse invalide. */
    private val PARAMS_SIGNATURE = Regex("(?i)^(sig|signature|token|expires?|hash|hmac|policy|key-pair-id|hdnts|st|e|x-amz-.*|x-goog-.*)$")
    private val MINIATURE_WORDPRESS = Regex("-\\d{2,4}x\\d{2,4}(?=\\.(?:jpe?g|png|webp|avif|gif)$)", RegexOption.IGNORE_CASE)

    private val CLOUDFLARE = Regex("/cdn-cgi/image/[^/]+/(.+)$")
    private val IPX = Regex("/_ipx/[^/]+/(.+)$")
    private val CLOUDINARY = Regex("(/(?:image|video)/(?:upload|fetch|private|authenticated)/)((?:[a-z]{1,3}_[^/]*/)+)")
    private val GOOGLE_CHEMIN = Regex("/[swh]\\d{2,5}(?:-[a-zA-Z0-9-]+)?/")
    private val GOOGLE_FIN = Regex("=[swh]\\d{1,5}[^/]*$")
    private val SHOPIFY = Regex("_(?:\\d+x\\d*|\\d*x\\d+|pico|icon|thumb|small|compact|medium|large|grande)(?:_crop_[a-z]+)?(?:@\\dx)?(?=\\.[a-zA-Z]{3,4}$)")
    private val IMGUR = Regex("^/([A-Za-z0-9]{5}|[A-Za-z0-9]{7})[sbtmlh](\\.[a-zA-Z]+)$")
    private val WP_SCALED = Regex("-scaled(?=\\.(?:jpe?g|png|webp)$)", RegexOption.IGNORE_CASE)
    private val DOSSIER_MINIATURE = Regex("/(?:thumbs?|thumbnails?|small|preview|resized)/", RegexOption.IGNORE_CASE)

    /** Paramètres de réduction retirés quand l'adresse n'est pas signée. */
    private fun sansReduction(u: android.net.Uri, extra: Set<String> = emptySet()): String? {
        val noms = u.queryParameterNames
        if (noms.any { PARAMS_SIGNATURE.matches(it) }) return null
        val aRetirer = noms.filter { it.lowercase() in PARAMS_REDUCTION || it.lowercase() in extra }.toSet()
        if (aRetirer.isEmpty()) return null
        val b = u.buildUpon().clearQuery()
        noms.filter { it !in aRetirer }.forEach { n -> u.getQueryParameters(n).forEach { v -> b.appendQueryParameter(n, v) } }
        return b.build().toString()
    }

    private fun absolue(base: String, cible: String): String? = runCatching {
        val c = cible.trim()
        when {
            c.startsWith("http://") || c.startsWith("https://") -> c
            c.startsWith("//") -> "https:$c"
            Regex("^[a-z0-9.-]+\\.[a-z]{2,}/").containsMatchIn(c) -> "https://$c"
            else -> java.net.URL(java.net.URL(base), c).toString()
        }
    }.getOrNull()

    /**
     * Versions plus grandes que l'on peut déduire d'une adresse de planche : fichier d'origine derrière un service
     * d'images (Cloudflare, Cloudinary, Next.js, Nuxt, proxys WordPress, wsrv, Blogger, Shopify, Imgur, Wix, X/Twitter,
     * Webtoon), miniatures WordPress, paramètres de taille ou de qualité. Les plus prometteuses d'abord.
     * Une version qui n'existe pas est simplement écartée au téléchargement.
     */
    fun versionsPleines(adresse: String): List<String> {
        val res = LinkedHashSet<String>()
        fun ajout(x: String?) {
            if (x != null && x != adresse && (x.startsWith("https://") || x.startsWith("http://"))) res.add(x)
        }
        runCatching {
            val u = android.net.Uri.parse(adresse)
            val hote = u.host?.lowercase() ?: return emptyList()
            val chemin = u.encodedPath ?: ""
            val origine = "${u.scheme}://${u.encodedAuthority}"

            // Proxys et optimiseurs d'images : l'adresse du fichier d'origine est contenue dans l'adresse.
            if (chemin.contains("/_next/image") || chemin.contains("/_vercel/image") || hote.endsWith("wsrv.nl") ||
                hote.endsWith("weserv.nl") || chemin.contains("/imageproxy") || chemin.contains("/image-proxy")
            ) {
                listOf("url", "src", "u", "image").firstNotNullOfOrNull { u.getQueryParameter(it) }?.let { ajout(absolue(adresse, it)) }
            }
            CLOUDFLARE.find(chemin)?.let { m ->
                val reste = android.net.Uri.decode(m.groupValues[1])
                ajout(if (reste.startsWith("http")) reste else "$origine/${reste.removePrefix("/")}")
            }
            IPX.find(chemin)?.let { m -> ajout("$origine/${android.net.Uri.decode(m.groupValues[1]).removePrefix("/")}") }
            if (Regex("^i\\d\\.wp\\.com$").matches(hote) && chemin.count { it == '/' } >= 2) {
                ajout("https://" + chemin.removePrefix("/"))
            }
            if (CLOUDINARY.containsMatchIn(chemin)) {
                ajout(u.buildUpon().encodedPath(CLOUDINARY.replace(chemin) { it.groupValues[1] }).build().toString())
            }
            if (hote.endsWith("googleusercontent.com") || hote.endsWith("bp.blogspot.com") || hote.endsWith("ggpht.com")) {
                val c2 = GOOGLE_CHEMIN.replace(chemin, "/s0/")
                if (c2 != chemin) ajout(u.buildUpon().encodedPath(c2).build().toString())
                if (GOOGLE_FIN.containsMatchIn(adresse)) ajout(GOOGLE_FIN.replace(adresse, "=s0"))
            }
            if (hote.endsWith("shopify.com") || chemin.contains("/cdn/shop/")) {
                val c2 = SHOPIFY.replace(chemin, "")
                if (c2 != chemin) ajout(u.buildUpon().encodedPath(c2).build().toString())
            }
            if (hote == "i.imgur.com") {
                IMGUR.find(chemin)?.let { m -> ajout(u.buildUpon().encodedPath("/" + m.groupValues[1] + m.groupValues[2]).build().toString()) }
            }
            if (hote.endsWith("wixstatic.com") && chemin.contains("/v1/")) {
                ajout(u.buildUpon().encodedPath(chemin.substringBefore("/v1/")).clearQuery().build().toString())
            }
            if (hote == "pbs.twimg.com" && u.getQueryParameter("name") != null) {
                val b = u.buildUpon().clearQuery()
                u.queryParameterNames.forEach { n -> b.appendQueryParameter(n, if (n == "name") "orig" else u.getQueryParameter(n)) }
                ajout(b.build().toString())
            }
            if (hote.endsWith("pstatic.net")) sansReduction(u, setOf("type"))?.let { ajout(it) }

            // Miniature WordPress (« -800x1200 », « -scaled ») et paramètres de taille, ensemble puis séparément.
            val c2 = WP_SCALED.replace(chemin.replace(MINIATURE_WORDPRESS, ""), "")
            val avecChemin = if (c2 != chemin) u.buildUpon().encodedPath(c2).build() else u
            sansReduction(avecChemin)?.let { ajout(it) }
            if (c2 != chemin) ajout(avecChemin.toString())
            sansReduction(u)?.let { ajout(it) }

            // Dossier de miniatures (« /thumbs/ », « /small/ »…) : en dernier, c'est la déduction la moins sûre.
            val c3 = DOSSIER_MINIATURE.replace(chemin, "/")
            if (c3 != chemin) ajout(u.buildUpon().encodedPath(c3).build().toString())
        }
        return res.toList().take(6)
    }

    /** Compatibilité : la version pleine résolution la plus probable, ou null. */
    fun versionPleine(adresse: String): String? = versionsPleines(adresse).firstOrNull()

    /** Toutes les adresses à comparer pour la planche [i] : versions déduites d'abord, puis celles de la page. */
    private fun candidats(t: Tache, i: Int): List<String> {
        val page = (listOf(t.images[i]) + t.variantes.getOrNull(i).orEmpty()).filter { it.isNotBlank() }.distinct()
        val pleines = page.flatMap { versionsPleines(it) }.filter { it !in page }
        return (page + pleines).distinct().take(14)
    }

    private class Recue(val url: String, val octets: ByteArray, val largeur: Int, val hauteur: Int) {
        val pixels: Long get() = largeur.toLong() * hauteur
        val rapport: Double get() = if (hauteur > 0) largeur.toDouble() / hauteur else 0.0
    }

    /** Dimensions réelles d'une image, sans la décoder entièrement ; (0, 0) si le format n'est pas lisible ici. */
    private fun mesurer(o: ByteArray): Pair<Int, Int> = runCatching {
        val op = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(o, 0, o.size, op)
        op.outWidth.coerceAtLeast(0) to op.outHeight.coerceAtLeast(0)
    }.getOrDefault(0 to 0)

    /** Même planche (et non une bannière ou une autre image) : proportions à 20 % près quand elles sont connues. */
    private fun memePlanche(a: Recue, reference: Recue?): Boolean {
        if (reference == null || a.rapport == 0.0 || reference.rapport == 0.0) return true
        return Math.abs(a.rapport - reference.rapport) / reference.rapport <= 0.2
    }

    private fun meilleure(a: Recue?, b: Recue): Recue =
        if (a == null || b.pixels > a.pixels || (b.pixels == a.pixels && b.octets.size > a.octets.size)) b else a

    private fun recevoir(url: String, t: Tache, agent: String = t.agent, grandEcran: Boolean = false): Recue? {
        val donnees = Reseau.lireOctets(url, t.pageUrl, null, agent, prive = t.prive, image = true, grandEcran = grandEcran)
        if (extensionImage(donnees) == null || donnees.size < 1500) return null
        val (w, h) = mesurer(donnees)
        return Recue(url, donnees, w, h)
    }

    /**
     * Récupère toutes les versions d'une planche et garde la plus grande. Si elle reste étroite, une dernière
     * tentative se présente comme un ordinateur à grand écran haute densité.
     */
    private suspend fun planche(t: Tache, i: Int): Recue? {
        val adresses = candidats(t, i)
        var reference: Recue? = null
        var choix: Recue? = null
        for ((k, url) in adresses.withIndex()) {
            coroutineContext.ensureActive()
            val essais = if (k == 0) 2 else 1
            for (tentative in 1..essais) {
                val r = try {
                    recevoir(url, t)
                } catch (e: IOException) {
                    if (e is RefusSite && e.code in 400..499) break
                    null
                } ?: continue
                if (reference == null) reference = r
                if (memePlanche(r, reference)) choix = meilleure(choix, r)
                break
            }
        }
        val c = choix
        if (c != null && c.largeur in 1..1199) {
            for (url in listOf(c.url, adresses.first()).distinct()) {
                val r = runCatching { recevoir(url, t, Confidentialite.agentOrdinateur, grandEcran = true) }.getOrNull() ?: continue
                if (memePlanche(r, reference)) choix = meilleure(choix, r)
            }
        }
        return choix
    }

    private fun existant(dossier: File, index: Int, n: Int): File? {
        val prefixe = index.plus(1).toString().padStart(largeur(n), '0') + "."
        return dossier.listFiles()?.firstOrNull { it.name.startsWith(prefixe) && !it.name.endsWith(".part") && it.length() > 0 }
    }

    private fun enregistrer(dossier: File, index: Int, n: Int, octets: ByteArray): Boolean {
        val ext = extensionImage(octets) ?: return false
        if (octets.size < 1500) return false
        val nom = index.plus(1).toString().padStart(largeur(n), '0') + "." + ext
        val tmp = File(dossier, "$nom.part")
        tmp.writeBytes(octets)
        return tmp.renameTo(File(dossier, nom))
    }

    suspend fun telecharger(t: Tache, dossier: File, avance: Avancement): Planches {
        val n = t.images.size
        if (n == 0) throw RefusSite("Aucune planche à télécharger.")
        val manquantes = ArrayList<Int>()
        var octets = 0L
        var basse = 0

        // 1. Pour chaque planche, toutes ses versions sont comparées et la plus grande est gardée
        //    (cookies et page d'origine du navigateur).
        for (i in 0 until n) {
            coroutineContext.ensureActive()
            existant(dossier, i, n)?.let { octets += it.length() }
            if (existant(dossier, i, n) != null) continue
            // Pages déjà refusées : l'utilisateur a choisi de garder celles qui ont été obtenues.
            if (t.accepterIncomplet) { manquantes.add(i); continue }
            avance(i.toFloat() / n, octets, "Page ${i + 1} sur $n · recherche de la meilleure version")
            val r = planche(t, i)
            if (r != null && enregistrer(dossier, i, n, r.octets)) {
                octets += r.octets.size
                if (r.largeur in 1 until LARGEUR_BASSE) basse++
                val dims = if (r.largeur > 0) " · ${r.largeur} × ${r.hauteur} px" else ""
                avance((i + 1).toFloat() / n, octets, "Page ${i + 1} sur $n$dims")
            } else manquantes.add(i)
        }

        // 2. Repli : récupération depuis la page elle-même (scripts gênants neutralisés au préalable).
        if (manquantes.isNotEmpty() && Reglages.extractionPage && !t.accepterIncomplet) {
            avance(null, octets, "Le site bloque ${manquantes.size} page(s) : récupération depuis la page")
            val recues = extraire(t, dossier, n, manquantes)
            manquantes.removeAll(recues.toSet())
        }

        // 3. Constat : le site résiste, mieux vaut passer à un autre site.
        if (manquantes.isNotEmpty() && !t.accepterIncomplet) throw PagesManquantes(manquantes.size, n)

        // Pages obtenues, dans l'ordre ; avec « Conserver », les pages manquantes sont simplement absentes.
        val presentes = (0 until n).mapNotNull { i -> existant(dossier, i, n)?.let { i to it.name } }
        if (presentes.isEmpty()) throw RefusSite("Aucune page n'a pu être récupérée sur ce site.")
        if (!t.accepterIncomplet && presentes.size < n) throw IOException("page manquante")
        val noms = presentes.map { it.second }
        val absentes = (0 until n).filter { i -> presentes.none { it.first == i } }.map { it + 1 }
        val manifeste = JSONObject()
            .put("format", "rio-poneglyph-pages")
            .put("version", 2)
            .put("titre", t.titre)
            .put("serie", t.serie)
            .put("numero", t.numero)
            .put("partie", t.partie)
            .put("cle_serie", t.cleSerie)
            .put("cle_element", t.cleElement)
            .put("sens", t.sens)
            .put("source", t.pageUrl)
            .put("pages", JSONArray(noms))
            .put("pages_manquantes", JSONArray(absentes))
        // Présentation du site, réduite aux pages réellement obtenues (dans le même ordre que « pages »).
        val miseEnPage = runCatching {
            if (t.miseEnPage.isBlank()) "" else {
                val m = JSONObject(t.miseEnPage)
                val toutes = m.optJSONArray("planches") ?: JSONArray()
                m.put("planches", JSONArray(presentes.map { (i, _) -> toutes.optJSONObject(i) ?: JSONObject() }))
                manifeste.put("mise_en_page", m)
                m.toString()
            }
        }.getOrDefault("")
        File(dossier, Depot.MANIFESTE).writeText(manifeste.toString(2))
        return Planches(noms, basse, miseEnPage)
    }

    /** En dessous de cette largeur, une planche est jugée en basse définition (les webtoons font 690 à 800 px). */
    private const val LARGEUR_BASSE = 640

    private suspend fun extraire(t: Tache, dossier: File, n: Int, indices: List<Int>): List<Int> {
        val recues = ArrayList<Int>()
        val urls = indices.map { candidats(t, it) }
        val cle = t.id + "-" + System.currentTimeMillis()
        val fin = withTimeoutOrNull(180_000L) {
            suspendCancellableCoroutine<Boolean> { suite ->
                val recepteur = object : RecepteurExtraction {
                    override fun image(index: Int, octets: ByteArray, mime: String) {
                        val i = indices.getOrNull(index) ?: return
                        if (enregistrer(dossier, i, n, octets)) synchronized(recues) { recues.add(i) }
                    }
                    override fun echec(index: Int) = Unit
                    override fun fini() { if (suite.isActive) suite.resume(true) }
                }
                val lance = Navigateur.extraireDansLaPage(t.ongletId, t.pageUrl, cle, urls, recepteur)
                if (!lance) suite.resume(false)
                suite.invokeOnCancellation { Navigateur.oublierExtraction(cle) }
            }
        }
        Navigateur.oublierExtraction(cle)
        if (fin == null) return synchronized(recues) { recues.toList() }
        return synchronized(recues) { recues.toList() }
    }
}

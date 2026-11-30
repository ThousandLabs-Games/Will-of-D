package com.thousandlabs.willofd.telechargement

import java.net.HttpURLConnection
import java.net.URL

/**
 * Façon de se présenter au serveur vidéo. Essayées dans l'ordre quand le site refuse ou renvoie une page web :
 * 0. comme le lecteur l'a fait (provenance et origine détectées) ;
 * 1. avec l'adresse complète de la page comme provenance, sans en-tête Origin ;
 * 2. idem, avec les cookies propres au serveur vidéo (ceux de son seul domaine, comme tout navigateur).
 */
data class Acces(val referer: String?, val origine: String?, val cookiesDuSite: Boolean) {
    companion object {
        fun liste(t: Tache): List<Acces> {
            val page = t.pageUrl.ifBlank { t.referer }.ifBlank { null }
            return listOf(
                Acces(t.referer.ifBlank { null }, t.origine.ifBlank { null }, false),
                Acces(page, null, false),
                Acces(page, null, true)
            ).distinct()
        }
    }
}

/** Le site a répondu par une page web : son contenu est gardé pour y chercher le vrai lien de la vidéo. */
class PageRecue(val html: String, val adressePage: String) :
    RefusSite("Le site a renvoyé une page web au lieu de la vidéo.")

/** Lien vidéo trouvé dans une page web : fichier direct, flux HLS, ou page intermédiaire (lecteur intégré). */
data class LienTrouve(val url: String, val genre: GenreMedia?, val page: Boolean)

object Replis {
    private const val MAX_HTML = 2 * 1024 * 1024

    fun estHtml(c: HttpURLConnection): Boolean {
        val type = c.contentType?.lowercase() ?: ""
        return type.startsWith("text/html") || type.startsWith("application/xhtml")
    }

    /** Ouvre la connexion en essayant les façons de se présenter jusqu'à obtenir autre chose qu'un refus ou une page web. */
    fun ouvrir(t: Tache, plage: String?, depuis: Int = 0): Pair<HttpURLConnection, Int> {
        val acces = Acces.liste(t)
        var derniere: HttpURLConnection? = null
        var derniereErreur: Exception? = null
        for (i in depuis.coerceIn(0, acces.size - 1) until acces.size) {
            derniere?.disconnect()
            derniere = null
            val a = acces[i]
            val c = try {
                Reseau.ouvrir(t.url, a.referer, a.origine, t.agent, plage, prive = t.prive, cookiesDuSite = a.cookiesDuSite)
            } catch (e: RefusSite) {
                derniereErreur = e
                continue
            }
            val code = c.responseCode
            val refus = code == 401 || code == 403 || ((code in 200..299) && estHtml(c))
            if (!refus || i == acces.size - 1) return c to i
            derniere = c
        }
        derniere?.let { return it to acces.size - 1 }
        throw derniereErreur ?: RefusSite("Le site a refusé le téléchargement.")
    }

    fun lireHtml(c: HttpURLConnection): String = runCatching {
        c.inputStream.use { e ->
            val sortie = java.io.ByteArrayOutputStream()
            val tampon = ByteArray(32 * 1024)
            while (sortie.size() < MAX_HTML) {
                val n = e.read(tampon)
                if (n < 0) break
                sortie.write(tampon, 0, n)
            }
            String(sortie.toByteArray(), Charsets.UTF_8)
        }
    }.getOrDefault("")

    private fun nettoyer(u: String): String = u.trim()
        .replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&").replace("\\u002F", "/")

    private val R_VIDEO = Regex("""<(?:video|source)\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val R_OG_1 = Regex("""<meta[^>]+(?:property|name)\s*=\s*["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["'][^>]*?content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val R_OG_2 = Regex("""<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]*?(?:property|name)\s*=\s*["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["']""", RegexOption.IGNORE_CASE)
    private val R_JS = Regex("""(?:file|src|source|url|hls|hlsUrl|videoUrl|video_url|mp4|playlist)["']?\s*[:=]\s*["']([^"'\s]+?\.(?:m3u8|mp4|webm|mkv|m4v)(?:\?[^"'\s]*)?)["']""", RegexOption.IGNORE_CASE)
    private val R_ABSOLU = Regex("""https?://[^"'\s<>()]+?\.(?:m3u8|mp4|webm|mkv|m4v)(?:\?[^"'\s<>()]*)?(?=["'\s<>()]|$)""", RegexOption.IGNORE_CASE)
    private val R_LIEN = Regex("""<a\b[^>]*?\bhref\s*=\s*["']([^"']+\.(?:mp4|webm|mkv|m4v)(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE)
    private val R_REFRESH = Regex("""<meta[^>]+http-equiv\s*=\s*["']refresh["'][^>]*?content\s*=\s*["'][^"']*?url\s*=\s*['"]?([^"'>\s]+)""", RegexOption.IGNORE_CASE)
    private val R_IFRAME = Regex("""<iframe\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val MOTS_ANNEXES = Regex("(?i)(preview|trailer|teaser|thumb|sprite|/ads?/|advert|promo)")

    /** Signes d'une page de vérification anti-robot (Cloudflare et semblables). */
    fun estVerificationAntiRobot(html: String): Boolean {
        val h = html.take(200_000).lowercase()
        return "challenge-platform" in h || "cf-chl" in h || "just a moment..." in h ||
            "cf-turnstile" in h || "g-recaptcha" in h || "hcaptcha" in h || "ddos-guard" in h
    }

    /** Liens vidéo trouvés dans la page, du plus sûr au moins sûr ; pages intermédiaires (lecteurs intégrés) en dernier. */
    fun liens(html: String, adressePage: String): List<LienTrouve> {
        if (html.isBlank()) return emptyList()
        val texte = html.replace("\\/", "/")
        val vus = LinkedHashSet<String>()
        val directs = ArrayList<LienTrouve>()
        val pages = ArrayList<LienTrouve>()

        fun absolue(brut: String): String? {
            val u = nettoyer(brut)
            if (u.isEmpty() || u.startsWith("data:") || u.startsWith("blob:") || u.startsWith("javascript:") || u.startsWith("about:")) return null
            val r = runCatching { URL(URL(adressePage), u).toString() }.getOrNull() ?: return null
            if (!r.startsWith("http://") && !r.startsWith("https://")) return null
            if (r.substringBefore('#') == adressePage.substringBefore('#')) return null
            return r
        }

        fun ajouterVideo(brut: String) {
            val u = absolue(brut) ?: return
            if (MOTS_ANNEXES.containsMatchIn(u)) return
            val genre = Detection.classer(u)
            if (genre == GenreMedia.DASH || genre == null) return
            if (vus.add(u)) directs.add(LienTrouve(u, genre, false))
        }

        fun ajouterPage(brut: String) {
            val u = absolue(brut) ?: return
            if (Detection.classer(u) != null) { ajouterVideo(u); return }
            val bloque = runCatching { com.thousandlabs.willofd.protection.Bloqueur.shouldBlock(u, adressePage) }.getOrDefault(false)
            if (bloque) return
            if (vus.add(u)) pages.add(LienTrouve(u, null, true))
        }

        R_VIDEO.findAll(texte).forEach { ajouterVideo(it.groupValues[1]) }
        R_OG_1.findAll(texte).forEach { ajouterVideo(it.groupValues[1]) }
        R_OG_2.findAll(texte).forEach { ajouterVideo(it.groupValues[1]) }
        R_JS.findAll(texte).forEach { ajouterVideo(it.groupValues[1]) }
        R_ABSOLU.findAll(texte).forEach { ajouterVideo(it.value) }
        R_LIEN.findAll(texte).forEach { ajouterVideo(it.groupValues[1]) }
        R_REFRESH.findAll(texte).forEach { ajouterPage(it.groupValues[1]) }
        R_IFRAME.findAll(texte).forEach { ajouterPage(it.groupValues[1]) }

        // Fichiers directs d'abord (le plus fiable), puis flux HLS, puis lecteurs intégrés.
        val tries = directs.sortedBy { if (it.genre == GenreMedia.DIRECT) 0 else 1 }
        return (tries + pages).take(6)
    }

    fun origineDe(url: String): String =
        runCatching { URL(url).let { "${it.protocol}://${it.authority}" } }.getOrDefault("")
}

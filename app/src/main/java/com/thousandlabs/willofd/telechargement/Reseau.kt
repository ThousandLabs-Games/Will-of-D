package com.thousandlabs.willofd.telechargement

import android.webkit.CookieManager
import com.thousandlabs.willofd.donnees.Reglages
import com.thousandlabs.willofd.protection.Confidentialite
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Refus clair d'un site (code HTTP, page web à la place du média…). */
open class RefusSite(message: String, val code: Int = 0) : IOException(message)

/**
 * Connexions de téléchargement : mêmes cookies, même agent et même page d'origine que le navigateur.
 * Seules les adresses web (https, ou http si « HTTPS uniquement » est désactivé) sont acceptées, jamais un fichier
 * du téléphone ni, depuis un site public, une adresse du réseau local.
 */
object Reseau {
    /**
     * Connexions gardées ouvertes entre deux morceaux d'un même site : à appeler au démarrage de l'application,
     * avant toute connexion. Sans cela, chaque morceau d'un flux refait toute la négociation HTTPS.
     */
    fun preparer() {
        System.setProperty("http.keepAlive", "true")
        System.setProperty("http.maxConnections", "48")
        System.setProperty("http.keepAliveDuration", "60000")
    }

    /** Taille maximale d'un texte (liste de lecture HLS) et d'un élément lu en mémoire (image, morceau, clé). */
    private const val MAX_TEXTE = 16L * 1024 * 1024
    private const val MAX_OCTETS = 96L * 1024 * 1024
    private const val ACCEPT_IMAGE = "image/png,image/jpeg;q=0.95,image/*;q=0.8,*/*;q=0.5"

    private fun controler(adresse: String, depart: String?): String {
        val u = runCatching { URL(adresse) }.getOrNull() ?: throw RefusSite("Adresse invalide")
        val schema = u.protocol.lowercase()
        if (schema != "https" && schema != "http") throw RefusSite("Type d'adresse refusé")
        val local = Confidentialite.estLocal(u.host)
        val departLocal = Confidentialite.estLocal(runCatching { URL(depart).host }.getOrNull())
        if (local && !departLocal) throw RefusSite("Adresse du réseau local refusée")
        if (schema == "http" && Reglages.httpsSeulement && !local) return "https" + adresse.substring(4)
        return adresse
    }

    private fun base(url: String?): String? =
        runCatching { URL(url).host?.lowercase() }.getOrNull()?.let { com.thousandlabs.willofd.protection.Bloqueur.baseDomain(it) }

    private fun memeSite(cible: String, page: String?): Boolean {
        val a = base(cible) ?: return false
        return page.isNullOrBlank() || a == base(page)
    }

    private fun origineDe(url: String): String =
        runCatching { URL(url).let { "${it.protocol}://${it.authority}/" } }.getOrDefault("")

    /**
     * Cookies envoyés au téléchargement : ceux de l'espace privé pour un onglet privé (jamais ceux des onglets normaux),
     * et, avec l'anti-pistage, aucun cookie vers un site tiers.
     */
    private fun cookiesPour(adresse: String, prive: Boolean, memeSite: Boolean, cookiesDuSite: Boolean = false): String? {
        // cookiesDuSite : seuls les cookies du domaine visé lui-même sont envoyés (repli quand le serveur vidéo l'exige).
        if (Reglages.antiPistage && !memeSite && !cookiesDuSite) return null
        val gestionnaire = if (prive) com.thousandlabs.willofd.navigateur.Navigateur.cookiesPrives else CookieManager.getInstance()
        return runCatching { gestionnaire?.getCookie(adresse) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun lireBorne(c: HttpURLConnection, max: Long, progres: ((Int) -> Unit)? = null): ByteArray {
        val annonce = c.contentLengthLong
        if (annonce > max) throw RefusSite("Élément trop volumineux")
        c.inputStream.use { entree ->
            val sortie = java.io.ByteArrayOutputStream(if (annonce in 1..max) annonce.toInt() else 64 * 1024)
            val tampon = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = entree.read(tampon)
                if (n < 0) break
                total += n
                if (total > max) throw RefusSite("Élément trop volumineux")
                sortie.write(tampon, 0, n)
                Regulateur.recu(n)
                progres?.invoke(n)
            }
            return sortie.toByteArray()
        }
    }

    fun ouvrir(
        url: String,
        referer: String?,
        origine: String?,
        agent: String,
        plage: String? = null,
        delai: Int = 20_000,
        prive: Boolean = false,
        cookiesDuSite: Boolean = false,
        image: Boolean = false,
        grandEcran: Boolean = false
    ): HttpURLConnection {
        var adresse = controler(url, referer ?: url)
        repeat(6) {
            val c = (URL(adresse).openConnection() as? HttpURLConnection ?: throw RefusSite("Type d'adresse refusé")).apply {
                instanceFollowRedirects = false
                connectTimeout = delai
                readTimeout = 45_000
                setRequestProperty("User-Agent", agent)
                // Planches : formats d'origine (JPEG, PNG) demandés en priorité, pour éviter les conversions
                // allégées que certains serveurs d'images font à la volée.
                setRequestProperty("Accept", if (image) ACCEPT_IMAGE else "*/*")
                if (grandEcran) {
                    // Indications d'écran large et haute densité : les services d'images adaptatifs envoient leur plus grande version.
                    setRequestProperty("Sec-CH-DPR", "3"); setRequestProperty("DPR", "3")
                    setRequestProperty("Sec-CH-Viewport-Width", "1920"); setRequestProperty("Viewport-Width", "1920")
                    setRequestProperty("Sec-CH-Width", "3840"); setRequestProperty("Width", "3840")
                }
                setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.7")
                setRequestProperty("Accept-Encoding", "identity")
                val memeSite = memeSite(adresse, referer)
                // Vers un autre site, seule l'origine de la page est transmise, comme dans un navigateur ordinaire.
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", if (memeSite) referer else origineDe(referer))
                if (!origine.isNullOrBlank()) setRequestProperty("Origin", origine)
                cookiesPour(adresse, prive, memeSite, cookiesDuSite)?.let { setRequestProperty("Cookie", it) }
                if (plage != null) setRequestProperty("Range", plage)
            }
            val code = c.responseCode
            if (code in 300..399) {
                val suite = c.getHeaderField("Location")
                c.disconnect()
                if (suite.isNullOrBlank()) throw RefusSite("Redirection sans destination", code)
                adresse = controler(URL(URL(adresse), suite).toString(), referer ?: url)
            } else return c
        }
        throw RefusSite("Trop de redirections")
    }

    fun lireTexte(url: String, referer: String?, origine: String?, agent: String, prive: Boolean = false, cookiesDuSite: Boolean = false): String {
        val c = ouvrir(url, referer, origine, agent, prive = prive, cookiesDuSite = cookiesDuSite)
        var lu = false
        try {
            if (c.responseCode !in 200..299) throw RefusSite("Le site a refusé l'accès (code ${c.responseCode}).", c.responseCode)
            val texte = String(lireBorne(c, MAX_TEXTE), Charsets.UTF_8)
            lu = true
            return texte
        } finally {
            // Lue jusqu'au bout, la connexion reste ouverte et sert au morceau suivant (pas de nouvelle poignée de main HTTPS).
            if (!lu) c.disconnect()
        }
    }

    fun lireOctets(
        url: String, referer: String?, origine: String?, agent: String, plage: String? = null, prive: Boolean = false,
        cookiesDuSite: Boolean = false, image: Boolean = false, grandEcran: Boolean = false,
        progres: ((Int) -> Unit)? = null
    ): ByteArray {
        val c = ouvrir(url, referer, origine, agent, plage, prive = prive, cookiesDuSite = cookiesDuSite, image = image, grandEcran = grandEcran)
        var lu = false
        try {
            if (c.responseCode !in 200..299) throw RefusSite("Le site a refusé l'accès (code ${c.responseCode}).", c.responseCode)
            val octets = lireBorne(c, MAX_OCTETS, progres)
            lu = true
            return octets
        } finally {
            if (!lu) c.disconnect()
        }
    }
}

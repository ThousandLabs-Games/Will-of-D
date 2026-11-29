package com.thousandlabs.willofd.telechargement

import android.webkit.CookieManager
import com.thousandlabs.willofd.donnees.Reglages
import com.thousandlabs.willofd.protection.Confidentialite
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Refus clair d'un site (code HTTP, page web à la place du média…). */
class RefusSite(message: String, val code: Int = 0) : IOException(message)

/**
 * Connexions de téléchargement : mêmes cookies, même agent et même page d'origine que le navigateur.
 * Seules les adresses web (https, ou http si « HTTPS uniquement » est désactivé) sont acceptées, jamais un fichier
 * du téléphone ni, depuis un site public, une adresse du réseau local.
 */
object Reseau {
    /** Taille maximale d'un texte (liste de lecture HLS) et d'un élément lu en mémoire (image, morceau, clé). */
    private const val MAX_TEXTE = 16L * 1024 * 1024
    private const val MAX_OCTETS = 96L * 1024 * 1024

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

    private fun lireBorne(c: HttpURLConnection, max: Long): ByteArray {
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
        delai: Int = 20_000
    ): HttpURLConnection {
        var adresse = controler(url, referer ?: url)
        repeat(6) {
            val c = (URL(adresse).openConnection() as? HttpURLConnection ?: throw RefusSite("Type d'adresse refusé")).apply {
                instanceFollowRedirects = false
                connectTimeout = delai
                readTimeout = 45_000
                setRequestProperty("User-Agent", agent)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.7")
                setRequestProperty("Accept-Encoding", "identity")
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                if (!origine.isNullOrBlank()) setRequestProperty("Origin", origine)
                runCatching { CookieManager.getInstance().getCookie(adresse) }.getOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Cookie", it) }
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

    fun lireTexte(url: String, referer: String?, origine: String?, agent: String): String {
        val c = ouvrir(url, referer, origine, agent)
        try {
            if (c.responseCode !in 200..299) throw RefusSite("Le site a refusé l'accès (code ${c.responseCode}).", c.responseCode)
            return String(lireBorne(c, MAX_TEXTE), Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    fun lireOctets(url: String, referer: String?, origine: String?, agent: String, plage: String? = null): ByteArray {
        val c = ouvrir(url, referer, origine, agent, plage)
        try {
            if (c.responseCode !in 200..299) throw RefusSite("Le site a refusé l'accès (code ${c.responseCode}).", c.responseCode)
            return lireBorne(c, MAX_OCTETS)
        } finally {
            c.disconnect()
        }
    }
}

package com.thousandlabs.willofd.telechargement

import com.thousandlabs.willofd.donnees.Reglages
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

/** Avancement : fraction (ou null si inconnue), octets reçus, texte. */
typealias Avancement = (Float?, Long, String) -> Unit

private fun resoudre(base: String, chemin: String): String = URL(URL(base), chemin.trim()).toString()

// ====================================================================== Vidéo directe

object MoteurDirect {

    /** Nombre de connexions ouvertes en même temps sur un même fichier. */
    private const val CONNEXIONS = 8
    /** En dessous de cette taille, une seule connexion suffit. */
    private const val TAILLE_MIN_MULTI = 4L * 1024 * 1024
    private const val TAILLE_MIN_PART = 1L * 1024 * 1024

    /**
     * Choisit le mode : en plusieurs connexions si le site accepte les plages (la plupart des serveurs vidéo
     * brident chaque connexion), sinon téléchargement classique. Renvoie le nom du fichier final.
     */
    suspend fun telecharger(t: Tache, dossier: File, avance: Avancement, profondeur: Int = 0): String {
        try {
            // Un téléchargement classique déjà commencé reprend tel quel.
            if (!File(dossier, "video.part").exists()) {
                val info = infoMulti(t, dossier)
                if (info != null) return telechargerMulti(t, dossier, info.total, info.type, info.acces, avance)
            }
            return telechargerSimple(t, dossier, avance)
        } catch (e: PageRecue) {
            return suivrePage(e, t, dossier, avance, profondeur)
        }
    }

    /**
     * Le site a répondu par une page web : on y cherche le vrai lien de la vidéo (fichier, flux HLS ou lecteur intégré)
     * et on le télécharge, sur deux niveaux au plus. Sinon, message clair selon la cause.
     */
    suspend fun suivrePage(e: PageRecue, t: Tache, dossier: File, avance: Avancement, profondeur: Int): String {
        if (profondeur < 2) {
            avance(null, 0L, "Le lien mène à une page : recherche de la vidéo")
            var derniere: Exception? = null
            for (lien in Replis.liens(e.html, e.adressePage)) {
                coroutineContext.ensureActive()
                val suite = t.copy(
                    url = lien.url,
                    genreMedia = lien.genre ?: GenreMedia.DIRECT,
                    referer = e.adressePage,
                    origine = Replis.origineDe(e.adressePage),
                    pageUrl = e.adressePage
                )
                try {
                    return if (lien.genre == GenreMedia.HLS) MoteurHls.telecharger(suite, dossier, avance, profondeur + 1)
                    else telecharger(suite, dossier, avance, profondeur + 1)
                } catch (x: kotlinx.coroutines.CancellationException) {
                    throw x
                } catch (x: RefusSite) {
                    derniere = x
                } catch (x: IOException) {
                    // Coupure réseau : on laisse la reprise automatique relancer le téléchargement.
                    throw x
                }
            }
            if (derniere != null && derniere !is PageRecue) throw derniere
        }
        if (Replis.estVerificationAntiRobot(e.html)) throw RefusSite(
            "Le site demande une vérification anti-robot. Ouvrez la vidéo dans Will of D, laissez la vérification se terminer, puis relancez le téléchargement."
        )
        throw RefusSite(
            "Ce lien mène à une page et non à la vidéo, et aucune vidéo n'y a été trouvée. Lancez la lecture de la vidéo sur le site, puis touchez le bouton Télécharger."
        )
    }

    private class InfoMulti(val total: Long, val type: String, val acces: Int)

    /** Taille totale et type si le site accepte les plages, d'après la note laissée ou un essai d'un octet. */
    private fun infoMulti(t: Tache, dossier: File): InfoMulti? {
        val note = File(dossier, "plages.txt")
        if (note.exists()) {
            val l = runCatching { note.readLines() }.getOrNull() ?: emptyList()
            val total = l.getOrNull(0)?.toLongOrNull()
            // La note ne vaut que pour la même adresse (un lien trouvé dans une page n'est pas la page elle-même).
            if (l.getOrNull(3) != t.url) return null
            if (total != null && total > 0) return InfoMulti(total, l.getOrNull(1) ?: "", l.getOrNull(2)?.toIntOrNull() ?: 0)
        }
        val (c, acces) = runCatching { Replis.ouvrir(t, "bytes=0-0") }.getOrNull() ?: return null
        try {
            if (c.responseCode != 206) return null
            val type = c.contentType ?: ""
            if (Replis.estHtml(c)) return null
            val total = c.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: return null
            if (total < TAILLE_MIN_MULTI) return null
            runCatching { c.inputStream.use { it.readBytes() } }
            verifierEspace(dossier, total)
            note.writeText("$total\n$type\n$acces\n${t.url}")
            return InfoMulti(total, type, acces)
        } catch (e: RefusSite) {
            throw e
        } catch (e: Exception) {
            return null
        } finally {
            c.disconnect()
        }
    }

    private suspend fun telechargerMulti(t: Tache, dossier: File, total: Long, type: String, acces: Int, avance: Avancement): String {
        val a = Acces.liste(t).let { it[acces.coerceIn(0, it.size - 1)] }
        val nb = ((total + TAILLE_MIN_PART - 1) / TAILLE_MIN_PART).coerceIn(1, CONNEXIONS.toLong()).toInt()
        val taillePart = (total + nb - 1) / nb
        val parts = (0 until nb).map { i ->
            val debut = i * taillePart
            val fin = minOf(total, debut + taillePart) - 1
            Triple(File(dossier, "video.part.$i"), debut, fin)
        }
        val recus = AtomicLong(parts.sumOf { (f, debut, fin) -> if (f.exists()) minOf(f.length(), fin - debut + 1) else 0L })
        val dernier = AtomicLong(0L)
        var erreur: Throwable? = null

        coroutineScope {
            parts.forEach { (fichier, debut, fin) ->
                launch {
                    val attendu = fin - debut + 1
                    var essai = 0
                    while (erreur == null) {
                        coroutineContext.ensureActive()
                        val deja = if (fichier.exists()) fichier.length() else 0L
                        if (deja >= attendu) break
                        try {
                            val c = Reseau.ouvrir(t.url, a.referer, a.origine, t.agent, "bytes=${debut + deja}-$fin", prive = t.prive, cookiesDuSite = a.cookiesDuSite)
                            try {
                                val code = c.responseCode
                                if (code != 206) throw RefusSite("Le site a refusé le téléchargement (code $code).", code)
                                c.inputStream.use { entree ->
                                    FileOutputStream(fichier, true).use { sortie ->
                                        val tampon = ByteArray(128 * 1024)
                                        var ecrits = deja
                                        while (ecrits < attendu) {
                                            coroutineContext.ensureActive()
                                            val n = entree.read(tampon, 0, minOf(tampon.size.toLong(), attendu - ecrits).toInt())
                                            if (n < 0) break
                                            sortie.write(tampon, 0, n)
                                            ecrits += n
                                            val r = recus.addAndGet(n.toLong())
                                            val maintenant = System.currentTimeMillis()
                                            val avant = dernier.get()
                                            if (maintenant - avant > 400 && dernier.compareAndSet(avant, maintenant)) {
                                                avance(r.toFloat() / total, r, "Téléchargement de la vidéo ($nb connexions)")
                                            }
                                        }
                                        sortie.flush()
                                    }
                                }
                            } finally {
                                c.disconnect()
                            }
                            // Connexion coupée en route : nouvel essai, compté seulement si rien n'a avancé.
                            val apres = if (fichier.exists()) fichier.length() else 0L
                            if (apres > deja) essai = 0
                            else if (apres < attendu && ++essai >= 6) { erreur = IOException("connexion interrompue, reprise possible"); break }
                        } catch (e: RefusSite) {
                            if (++essai >= 3) { erreur = e; break }
                            delay(1500L * essai)
                        } catch (e: IOException) {
                            if (++essai >= 6) { erreur = e; break }
                            delay(1000L * essai)
                        }
                    }
                }
            }
        }
        erreur?.let { throw it }

        // Assemblage : chaque partie est ajoutée au fichier final puis effacée (peu d'espace en plus).
        // En cas d'arrêt pendant l'assemblage, le téléchargement classique reprend la suite de « video.part ».
        avance(1f, total, "Assemblage de la vidéo")
        val partiel = File(dossier, "video.part")
        FileOutputStream(partiel).use { sortie ->
            parts.forEach { (fichier, _, _) ->
                coroutineContext.ensureActive()
                fichier.inputStream().use { it.copyTo(sortie, 256 * 1024) }
            }
            sortie.flush()
            sortie.fd.sync()
        }
        parts.forEach { it.first.delete() }
        File(dossier, "plages.txt").delete()
        if (partiel.length() != total) throw IOException("assemblage incomplet, reprise possible")
        return finaliser(partiel, dossier, type, t.url)
    }

    /** Téléchargement classique sur une seule connexion, avec reprise (en-tête Range). */
    private suspend fun telechargerSimple(t: Tache, dossier: File, avance: Avancement): String {
        val partiel = File(dossier, "video.part")
        var deja = if (partiel.exists()) partiel.length() else 0L
        // Refus ou page web : nouvel essai avec la page comme provenance, puis avec les cookies du serveur vidéo.
        val c = Replis.ouvrir(t, if (deja > 0) "bytes=$deja-" else null).first
        try {
            val code = c.responseCode
            if (code == 416 && deja > 0) {
                // Le fichier était déjà complet.
                return finaliser(partiel, dossier, c.contentType, t.url)
            }
            if (code !in 200..299) throw RefusSite("Le site a refusé le téléchargement (code $code).", code)
            val type = c.contentType ?: ""
            if (Replis.estHtml(c)) throw PageRecue(Replis.lireHtml(c), c.url.toString())
            if (code == 200 && deja > 0) { deja = 0; partiel.delete() }
            val longueur = c.contentLengthLong
            val total = if (longueur > 0) deja + longueur else -1L
            verifierEspace(dossier, if (longueur > 0) longueur else 0L)
            c.inputStream.use { entree ->
                FileOutputStream(partiel, deja > 0).use { sortie ->
                    val tampon = ByteArray(128 * 1024)
                    var recus = deja
                    var dernier = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = entree.read(tampon)
                        if (n < 0) break
                        sortie.write(tampon, 0, n)
                        recus += n
                        // Flux sans fin ou taille annoncée fausse : arrêt avant de remplir le téléphone.
                        if ((recus - deja) % (64L * 1024 * 1024) < n) verifierEspace(dossier, 0L)
                        val maintenant = System.currentTimeMillis()
                        if (maintenant - dernier > 400) {
                            dernier = maintenant
                            avance(if (total > 0) recus.toFloat() / total else null, recus, "Téléchargement de la vidéo")
                        }
                    }
                    sortie.flush()
                    sortie.fd.sync()
                    if (total > 0 && recus < total) throw IOException("connexion interrompue, reprise possible")
                }
            }
            return finaliser(partiel, dossier, type, t.url)
        } finally {
            c.disconnect()
        }
    }

    private fun finaliser(partiel: File, dossier: File, type: String?, url: String): String {
        // Une page web ou un script déguisé en vidéo est refusé : une vidéo ne commence jamais par « < ».
        val debut = partiel.inputStream().use { e -> ByteArray(64).let { b -> b.copyOf(e.read(b).coerceAtLeast(0)) } }
        val texte = String(debut, Charsets.ISO_8859_1).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (texte.startsWith("<")) {
            val html = if (partiel.length() <= 2L * 1024 * 1024) runCatching { partiel.readText() }.getOrDefault("") else ""
            partiel.delete()
            throw PageRecue(html, url)
        }
        if (partiel.length() < 32 * 1024) {
            partiel.delete()
            throw RefusSite("Fichier trop petit : ce n'est probablement pas la vidéo.")
        }
        val ext = when {
            type?.contains("webm") == true -> "webm"
            type?.contains("matroska") == true -> "mkv"
            type?.contains("mp2t") == true -> "ts"
            else -> url.substringBefore('?').substringAfterLast('.', "mp4").lowercase().takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "mp4"
        }
        val nom = "video.$ext"
        if (!partiel.renameTo(File(dossier, nom))) throw IOException("enregistrement impossible")
        return nom
    }
}

// ====================================================================== Flux HLS

object MoteurHls {
    private const val MORCEAUX_SIMULTANES = 8

    private class Variante(val url: String, val bande: Long, val hauteur: Int, val audio: String?)
    private class Cle(val methode: String, val uri: String?, val iv: ByteArray?)
    private class Segment(val url: String, val cle: Cle?, val sequence: Long, val plage: String?)

    private fun attributs(ligne: String): Map<String, String> {
        val r = HashMap<String, String>()
        val m = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(ligne.substringAfter(':'))
        m.forEach { r[it.groupValues[1]] = it.groupValues[2].trim('"') }
        return r
    }

    private fun hexVersOctets(h: String): ByteArray {
        val s = h.removePrefix("0x").removePrefix("0X").padStart(32, '0')
        return ByteArray(16) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    class VarianteHls(val url: String, val bande: Long, val hauteur: Int)

    /** Qualités d'une liste principale HLS dont l'image et le son sont réunis (les autres donneraient une vidéo muette). */
    fun variantesMuxees(texte: String, base: String): List<VarianteHls> {
        val lignes = texte.lines().map { it.trim() }
        val audiosExternes = HashSet<String>()
        lignes.filter { it.startsWith("#EXT-X-MEDIA:") }.forEach { l ->
            val a = attributs(l)
            if (a["TYPE"] == "AUDIO" && !a["URI"].isNullOrBlank()) a["GROUP-ID"]?.let { audiosExternes.add(it) }
        }
        val r = ArrayList<VarianteHls>()
        for (i in lignes.indices) {
            if (!lignes[i].startsWith("#EXT-X-STREAM-INF")) continue
            val a = attributs(lignes[i])
            if (a["AUDIO"] != null && a["AUDIO"] in audiosExternes) continue
            val uri = lignes.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            val hauteur = a["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: 0
            r.add(VarianteHls(resoudre(base, uri), a["BANDWIDTH"]?.toLongOrNull() ?: 0L, hauteur))
        }
        return r
    }

    private fun choisirVariante(texte: String, base: String): String {
        val lignes = texte.lines().map { it.trim() }
        val audiosExternes = HashSet<String>()
        lignes.filter { it.startsWith("#EXT-X-MEDIA:") }.forEach { l ->
            val a = attributs(l)
            if (a["TYPE"] == "AUDIO" && !a["URI"].isNullOrBlank()) a["GROUP-ID"]?.let { audiosExternes.add(it) }
        }
        val variantes = ArrayList<Variante>()
        for (i in lignes.indices) {
            if (!lignes[i].startsWith("#EXT-X-STREAM-INF")) continue
            val a = attributs(lignes[i])
            val uri = lignes.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            val hauteur = a["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: 0
            variantes.add(Variante(resoudre(base, uri), a["BANDWIDTH"]?.toLongOrNull() ?: 0L, hauteur, a["AUDIO"]))
        }
        if (variantes.isEmpty()) throw RefusSite("Flux vidéo vide.")
        val muxees = variantes.filter { it.audio == null || it.audio !in audiosExternes }
        if (muxees.isEmpty()) throw RefusSite("Ce flux sépare l'image et le son : il n'est pas encore pris en charge. Essayez un autre lecteur ou un autre site.")
        val plafond = Reglages.plafondQualite()
        val possibles = muxees.filter { it.hauteur == 0 || it.hauteur <= plafond }.ifEmpty { listOf(muxees.minBy { it.bande }) }
        return possibles.maxBy { it.bande }.url
    }

    private fun lireSegments(texte: String, base: String): Pair<List<Segment>, String?> {
        val lignes = texte.lines().map { it.trim() }
        if (lignes.any { it.startsWith("#EXT-X-KEY") && (it.contains("SAMPLE-AES") || it.contains("com.widevine") || it.contains("com.apple.streamingkeydelivery")) }) {
            throw RefusSite("Cette vidéo est protégée (DRM) : son téléchargement est impossible.")
        }
        if (lignes.none { it.startsWith("#EXT-X-ENDLIST") } && lignes.none { it.startsWith("#EXT-X-PLAYLIST-TYPE:VOD") }) {
            throw RefusSite("Diffusion en direct : seul un épisode ou un film complet peut être téléchargé.")
        }
        var sequence = lignes.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLongOrNull() ?: 0L
        var cle: Cle? = null
        var init: String? = null
        var plage: String? = null
        var finPlage = 0L
        val segments = ArrayList<Segment>()
        var attendSegment = false
        for (l in lignes) {
            when {
                l.startsWith("#EXT-X-KEY:") -> {
                    val a = attributs(l)
                    val m = a["METHOD"] ?: "NONE"
                    cle = if (m == "NONE") null else Cle(m, a["URI"]?.let { resoudre(base, it) }, a["IV"]?.let { hexVersOctets(it) })
                    if (cle != null && cle!!.methode != "AES-128") throw RefusSite("Chiffrement de flux non pris en charge (${cle!!.methode}).")
                }
                l.startsWith("#EXT-X-MAP:") -> init = attributs(l)["URI"]?.let { resoudre(base, it) }
                l.startsWith("#EXT-X-BYTERANGE:") -> {
                    val v = l.substringAfter(':')
                    val longueur = v.substringBefore('@').toLongOrNull() ?: 0L
                    val debut = if (v.contains('@')) v.substringAfter('@').toLongOrNull() ?: finPlage else finPlage
                    plage = "bytes=$debut-${debut + longueur - 1}"
                    finPlage = debut + longueur
                }
                l.startsWith("#EXTINF") -> attendSegment = true
                l.isNotEmpty() && !l.startsWith("#") && attendSegment -> {
                    segments.add(Segment(resoudre(base, l), cle, sequence, plage))
                    sequence++
                    plage = null
                    attendSegment = false
                }
            }
        }
        if (segments.isEmpty()) throw RefusSite("Aucun morceau de vidéo dans ce flux.")
        return segments to init
    }

    /** Retire un éventuel faux en-tête d'image placé devant les morceaux TS (procédé courant des sites de streaming). */
    private fun nettoyerTs(o: ByteArray): ByteArray {
        if (o.size > 400 && o[0] == 0x47.toByte() && o[188] == 0x47.toByte()) return o
        val limite = minOf(o.size - 377, 64 * 1024)
        for (i in 0 until limite.coerceAtLeast(0)) {
            if (o[i] == 0x47.toByte() && o[i + 188] == 0x47.toByte() && o[i + 376] == 0x47.toByte()) return o.copyOfRange(i, o.size)
        }
        return o
    }

    private fun dechiffrer(donnees: ByteArray, cle: ByteArray, iv: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(cle, "AES"), IvParameterSpec(iv))
        return c.doFinal(donnees)
    }

    private fun ivSequence(n: Long): ByteArray = ByteArray(16).also { b -> for (i in 0 until 8) b[15 - i] = (n shr (8 * i)).toByte() }

    suspend fun telecharger(t: Tache, dossier: File, avance: Avancement, profondeur: Int = 0): String =
        try {
            telechargerFlux(t, dossier, avance)
        } catch (e: PageRecue) {
            MoteurDirect.suivrePage(e, t, dossier, avance, profondeur)
        }

    private suspend fun telechargerFlux(t: Tache, dossier: File, avance: Avancement): String {
        avance(null, 0L, "Lecture du flux vidéo")
        var url = t.url
        // Liste du flux : on essaie les façons de se présenter jusqu'à recevoir une vraie liste HLS.
        var texte = ""
        var a = Acces.liste(t).first()
        var refus: Exception? = null
        for (essai in Acces.liste(t)) {
            val lu = try {
                Reseau.lireTexte(url, essai.referer, essai.origine, t.agent, prive = t.prive, cookiesDuSite = essai.cookiesDuSite)
            } catch (e: RefusSite) {
                if (e.code != 401 && e.code != 403) throw e
                refus = e
                continue
            }
            texte = lu
            a = essai
            if (lu.trimStart().startsWith("#EXTM3U")) break
        }
        if (texte.isEmpty() && refus != null) throw refus
        if (!texte.trimStart().startsWith("#EXTM3U")) {
            if (texte.trimStart().startsWith("<")) throw PageRecue(texte, url)
            throw RefusSite("Le flux n'est pas lisible (liste HLS attendue).")
        }
        if (texte.contains("#EXT-X-STREAM-INF")) {
            url = choisirVariante(texte, url)
            texte = Reseau.lireTexte(url, a.referer, a.origine, t.agent, prive = t.prive, cookiesDuSite = a.cookiesDuSite)
        }
        val (segments, init) = lireSegments(texte, url)
        // Liste piégée (des millions de morceaux) : refusée.
        if (segments.isEmpty() || segments.size > 50_000) throw RefusSite("Flux vidéo anormal : téléchargement refusé.")
        val morceaux = File(dossier, "morceaux").apply { mkdirs() }
        val cles = ConcurrentHashMap<String, ByteArray>()
        val faits = AtomicInteger(morceaux.listFiles()?.count { it.name.endsWith(".seg") } ?: 0)
        val octets = AtomicLong(morceaux.listFiles()?.filter { it.name.endsWith(".seg") }?.sumOf { it.length() } ?: 0L)
        val suivant = AtomicInteger(0)
        var erreur: Throwable? = null

        coroutineScope {
            // 8 morceaux à la fois, sur des connexions réutilisées : bien plus rapide que 4 connexions neuves.
            repeat(MORCEAUX_SIMULTANES) {
                launch {
                    while (erreur == null) {
                        val i = suivant.getAndIncrement()
                        if (i >= segments.size) break
                        val fichier = File(morceaux, "%06d.seg".format(i))
                        if (fichier.exists()) continue
                        val s = segments[i]
                        var essai = 0
                        while (true) {
                            coroutineContext.ensureActive()
                            try {
                                var donnees = Reseau.lireOctets(s.url, a.referer, a.origine, t.agent, s.plage, prive = t.prive, cookiesDuSite = a.cookiesDuSite)
                                s.cle?.let { k ->
                                    val uri = k.uri ?: throw RefusSite("Clé du flux introuvable.")
                                    val cle = cles.getOrPut(uri) { Reseau.lireOctets(uri, a.referer, a.origine, t.agent, prive = t.prive, cookiesDuSite = a.cookiesDuSite) }
                                    if (cle.size != 16) throw RefusSite("Clé du flux refusée par le site.")
                                    donnees = dechiffrer(donnees, cle, k.iv ?: ivSequence(s.sequence))
                                }
                                if (init == null) donnees = nettoyerTs(donnees)
                                if (i % 200 == 0) verifierEspace(dossier, 0L)
                                val tmp = File(morceaux, "%06d.part".format(i))
                                tmp.writeBytes(donnees)
                                if (!tmp.renameTo(fichier)) throw IOException("écriture impossible")
                                octets.addAndGet(donnees.size.toLong())
                                val n = faits.incrementAndGet()
                                avance(n.toFloat() / segments.size, octets.get(), "Morceau $n sur ${segments.size}")
                                break
                            } catch (e: RefusSite) {
                                if (++essai >= 3) { erreur = e; break }
                                delay(1500L * essai)
                            } catch (e: IOException) {
                                if (++essai >= 4) { erreur = e; break }
                                delay(1500L * essai)
                            }
                        }
                    }
                }
            }
        }
        erreur?.let { throw it }

        avance(1f, octets.get(), "Assemblage de la vidéo")
        val ext = if (init != null) "mp4" else "ts"
        val sortie = File(dossier, "video.$ext.part")
        verifierEspace(dossier, octets.get())
        FileOutputStream(sortie).use { out ->
            if (init != null) out.write(Reseau.lireOctets(init, a.referer, a.origine, t.agent, prive = t.prive, cookiesDuSite = a.cookiesDuSite))
            for (i in segments.indices) {
                coroutineContext.ensureActive()
                File(morceaux, "%06d.seg".format(i)).inputStream().use { it.copyTo(out, 256 * 1024) }
            }
            out.flush()
            out.fd.sync()
        }
        val nom = "video.$ext"
        if (!sortie.renameTo(File(dossier, nom))) throw IOException("assemblage impossible")
        morceaux.deleteRecursively()
        return nom
    }
}

internal fun verifierEspace(dossier: File, besoin: Long) {
    val libre = dossier.usableSpace
    if (libre < besoin + 200L * 1024 * 1024) throw RefusSite("Espace insuffisant sur le téléphone.")
}

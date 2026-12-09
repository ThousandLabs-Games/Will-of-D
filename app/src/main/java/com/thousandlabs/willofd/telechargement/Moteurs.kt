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
    private const val CONNEXIONS = 16
    /** En dessous de cette taille, une seule connexion suffit. */
    private const val TAILLE_MIN_MULTI = 2L * 1024 * 1024
    /** Taille d'un bloc : petite pour qu'aucune connexion lente ne retarde la fin, assez grande pour limiter les demandes. */
    private const val BLOC_MIN = 1L * 1024 * 1024
    private const val BLOC_MAX = 8L * 1024 * 1024
    /** Ancien découpage (version 1.4) en 8 parties fixes, repris s'il est trouvé. */
    private const val ANCIEN_NB_MAX = 8
    private const val ANCIEN_TAILLE_PART = 1L * 1024 * 1024

    /**
     * Choisit le mode : en plusieurs connexions si le site accepte les plages (la plupart des serveurs vidéo
     * brident chaque connexion), sinon téléchargement classique. Renvoie le nom du fichier final.
     */
    suspend fun telecharger(t: Tache, dossier: File, avance: Avancement, profondeur: Int = 0): String {
        try {
            // Plusieurs connexions dès que le site le permet, y compris pour un téléchargement déjà commencé
            // sur une seule connexion : ce qui a été reçu est gardé, seule la suite est découpée.
            val info = infoMulti(t, dossier)
            if (info != null) return telechargerMulti(t, dossier, info, avance)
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

    /** Plan d'un téléchargement en blocs : taille totale, type, façon de se présenter, début des blocs, taille d'un bloc. */
    private class InfoMulti(val total: Long, val type: String, val acces: Int, val base: Long, val bloc: Long)

    private fun note(dossier: File) = File(dossier, "plages.txt")
    private fun fichierMulti(dossier: File) = File(dossier, "video.multi")
    private fun fichierBlocs(dossier: File) = File(dossier, "blocs.txt")

    /**
     * Prépare (ou retrouve) le téléchargement en blocs. Renvoie null si le site n'accepte pas les plages
     * ou si le fichier est trop petit : on garde alors une seule connexion.
     */
    private fun infoMulti(t: Tache, dossier: File): InfoMulti? {
        val n = note(dossier)
        if (n.exists()) {
            val l = runCatching { n.readLines() }.getOrNull() ?: emptyList()
            // La note ne vaut que pour la même adresse (un lien trouvé dans une page n'est pas la page elle-même).
            if (l.getOrNull(3) != t.url) return null
            val total = l.getOrNull(0)?.toLongOrNull() ?: 0L
            val base = l.getOrNull(4)?.toLongOrNull()
            val bloc = l.getOrNull(5)?.toLongOrNull()
            if (total > 0 && base != null && bloc != null && fichierMulti(dossier).exists()) {
                return InfoMulti(total, l.getOrNull(1) ?: "", l.getOrNull(2)?.toIntOrNull() ?: 0, base, bloc)
            }
            if (total > 0 && base == null) {
                // Téléchargement commencé avec la version précédente (8 parties fixes) : converti sans rien perdre.
                return runCatching { convertirAncien(t, dossier, total, l.getOrNull(1) ?: "", l.getOrNull(2)?.toIntOrNull() ?: 0) }.getOrNull()
            }
        }
        val (c, acces) = runCatching { Replis.ouvrir(t, "bytes=0-0") }.getOrNull() ?: return null
        try {
            if (c.responseCode != 206) return null
            val type = c.contentType ?: ""
            if (Replis.estHtml(c)) return null
            val total = c.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: return null
            if (total < TAILLE_MIN_MULTI) return null
            runCatching { c.inputStream.use { it.readBytes() } }
            // Début déjà reçu sur une seule connexion : il est gardé tel quel.
            val partiel = File(dossier, "video.part")
            val base = if (partiel.exists()) partiel.length().coerceAtMost(total) else 0L
            if (base >= total) return null
            verifierEspace(dossier, total - base)
            val multi = fichierMulti(dossier)
            if (partiel.exists()) {
                if (!partiel.renameTo(multi)) return null
            } else multi.delete()
            fichierBlocs(dossier).delete()
            val bloc = ((total - base) / 96).coerceIn(BLOC_MIN, BLOC_MAX)
            n.writeText("$total\n$type\n$acces\n${t.url}\n$base\n$bloc")
            return InfoMulti(total, type, acces, base, bloc)
        } catch (e: RefusSite) {
            throw e
        } catch (e: Exception) {
            return null
        } finally {
            c.disconnect()
        }
    }

    /** Reprend les parties d'un téléchargement de la version précédente : elles sont recopiées à leur place dans le fichier unique. */
    private fun convertirAncien(t: Tache, dossier: File, total: Long, type: String, acces: Int): InfoMulti? {
        val nb = ((total + ANCIEN_TAILLE_PART - 1) / ANCIEN_TAILLE_PART).coerceIn(1, ANCIEN_NB_MAX.toLong()).toInt()
        val taillePart = (total + nb - 1) / nb
        val bloc = (total / 96).coerceIn(BLOC_MIN, BLOC_MAX)
        val multi = fichierMulti(dossier)
        val faits = HashSet<Int>()
        java.io.RandomAccessFile(multi, "rw").use { raf ->
            raf.setLength(total)
            for (i in 0 until nb) {
                val f = File(dossier, "video.part.$i")
                if (!f.exists()) continue
                val debut = i * taillePart
                val fin = minOf(total, debut + taillePart)
                val longueur = minOf(f.length(), fin - debut)
                f.inputStream().use { e ->
                    raf.seek(debut)
                    val tampon = ByteArray(256 * 1024)
                    var reste = longueur
                    while (reste > 0) {
                        val n = e.read(tampon, 0, minOf(tampon.size.toLong(), reste).toInt())
                        if (n < 0) break
                        raf.write(tampon, 0, n)
                        reste -= n
                    }
                }
                // Blocs entièrement couverts par ce qui avait été reçu.
                val zoneFin = debut + longueur
                var b = ((debut + bloc - 1) / bloc).toInt()
                while (true) {
                    val d = b * bloc
                    val f2 = minOf(total, d + bloc)
                    if (f2 > zoneFin || d >= total) break
                    faits.add(b)
                    b++
                }
            }
        }
        (0 until nb).forEach { File(dossier, "video.part.$it").delete() }
        fichierBlocs(dossier).writeText(faits.joinToString("\n") + if (faits.isNotEmpty()) "\n" else "")
        note(dossier).writeText("$total\n$type\n$acces\n${t.url}\n0\n$bloc")
        return InfoMulti(total, type, acces, 0L, bloc)
    }

    /**
     * Téléchargement en blocs : jusqu'à 16 connexions (selon ce que le réseau supporte, voir [Regulateur]) puisent dans une file de petits blocs et écrivent chacun
     * directement à sa place dans le fichier final (aucun assemblage à la fin). Une connexion lente ne retarde
     * qu'un petit bloc, et les blocs terminés sont notés pour reprendre exactement là où on s'est arrêté.
     */
    private suspend fun telechargerMulti(t: Tache, dossier: File, info: InfoMulti, avance: Avancement): String {
        val a = Acces.liste(t).let { it[info.acces.coerceIn(0, it.size - 1)] }
        val total = info.total
        val nbBlocs = ((total - info.base + info.bloc - 1) / info.bloc).toInt()
        fun debutBloc(i: Int) = info.base + i * info.bloc
        fun finBloc(i: Int) = minOf(total, debutBloc(i) + info.bloc) - 1

        val journal = fichierBlocs(dossier)
        val faits: MutableSet<Int> = java.util.Collections.synchronizedSet(HashSet<Int>())
        runCatching { journal.readLines().mapNotNull { it.trim().toIntOrNull() }.filter { it in 0 until nbBlocs }.forEach { faits.add(it) } }
        val aFaire = (0 until nbBlocs).filter { it !in faits }
        val recus = AtomicLong(info.base + faits.sumOf { finBloc(it) - debutBloc(it) + 1 })
        val dernier = AtomicLong(0L)
        val suivant = AtomicInteger(0)
        var erreur: Throwable? = null

        java.io.RandomAccessFile(fichierMulti(dossier), "rw").use { raf ->
            if (raf.length() != total) raf.setLength(total)
            val canal = raf.channel
            val ecritureJournal = Any()
            coroutineScope {
                repeat(minOf(CONNEXIONS, aFaire.size.coerceAtLeast(1))) {
                    launch {
                        val tampon = ByteArray(256 * 1024)
                        while (erreur == null) {
                            val k = suivant.getAndIncrement()
                            if (k >= aFaire.size) break
                            val i = aFaire[k]
                            val debut = debutBloc(i)
                            val fin = finBloc(i)
                            var ecrits = 0L
                            var essai = 0
                            while (erreur == null && debut + ecrits <= fin) {
                                coroutineContext.ensureActive()
                                try {
                                  val complet = Regulateur.avec {
                                    val c = Reseau.ouvrir(t.url, a.referer, a.origine, t.agent, "bytes=${debut + ecrits}-$fin", prive = t.prive, cookiesDuSite = a.cookiesDuSite)
                                    var complet = false
                                    try {
                                        val code = c.responseCode
                                        if (code != 206) throw RefusSite("Le site a refusé le téléchargement (code $code).", code)
                                        c.inputStream.use { entree ->
                                            while (debut + ecrits <= fin) {
                                                coroutineContext.ensureActive()
                                                val n = entree.read(tampon, 0, minOf(tampon.size.toLong(), fin - debut - ecrits + 1).toInt())
                                                if (n < 0) break
                                                val tamponNio = java.nio.ByteBuffer.wrap(tampon, 0, n)
                                                var position = debut + ecrits
                                                while (tamponNio.hasRemaining()) position += canal.write(tamponNio, position)
                                                ecrits += n
                                                Regulateur.recu(n)
                                                val r = recus.addAndGet(n.toLong())
                                                val maintenant = System.currentTimeMillis()
                                                val avant = dernier.get()
                                                if (maintenant - avant > 400 && dernier.compareAndSet(avant, maintenant)) {
                                                    avance(r.toFloat() / total, r, "Téléchargement de la vidéo" + Regulateur.etat())
                                                }
                                            }
                                        }
                                        complet = debut + ecrits > fin
                                    } finally {
                                        // Bloc lu jusqu'au bout : la connexion reste ouverte pour le bloc suivant.
                                        if (!complet) c.disconnect()
                                    }
                                    complet
                                  }
                                    if (!complet) {
                                        // Bloc coupé en route : ce qui a été reçu est gardé, la suite est redemandée.
                                        Regulateur.echec()
                                        if (++essai >= 10) { erreur = IOException("connexion interrompue, reprise possible"); break }
                                    }
                                } catch (e: RefusSite) {
                                    // Trop de demandes à la fois (429, 503) : on patiente au lieu d'abandonner.
                                    val passager = e.code == 429 || e.code == 503
                                    if (++essai >= (if (passager) 8 else 3)) { erreur = e; break }
                                    delay((if (passager) 2000L else 1500L) * essai)
                                } catch (e: IOException) {
                                    // Réseau faible : moins de connexions à la fois, attente de plus en plus longue.
                                    Regulateur.echec()
                                    if (++essai >= 10) { erreur = e; break }
                                    delay(minOf(10_000L, 1000L * essai))
                                }
                            }
                            if (debut + ecrits > fin) {
                                faits.add(i)
                                synchronized(ecritureJournal) { runCatching { journal.appendText("$i\n") } }
                            }
                        }
                    }
                }
            }
            erreur?.let { throw it }
            canal.force(true)
        }

        if (faits.size < nbBlocs) throw IOException("blocs manquants, reprise possible")
        avance(1f, total, "Vérification de la vidéo")
        val partiel = File(dossier, "video.part")
        partiel.delete()
        if (!fichierMulti(dossier).renameTo(partiel)) throw IOException("enregistrement impossible")
        journal.delete()
        note(dossier).delete()
        return finaliser(partiel, dossier, info.type, t.url)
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
                        Regulateur.recu(n)
                        recus += n
                        // Flux sans fin ou taille annoncée fausse : arrêt avant de remplir le téléphone.
                        if ((recus - deja) % (64L * 1024 * 1024) < n) verifierEspace(dossier, 0L)
                        val maintenant = System.currentTimeMillis()
                        if (maintenant - dernier > 400) {
                            dernier = maintenant
                            avance(if (total > 0) recus.toFloat() / total else null, recus, "Téléchargement de la vidéo" + Regulateur.etat())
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
    private const val MORCEAUX_SIMULTANES = 12

    private class Variante(val url: String, val bande: Long, val hauteur: Int, val audio: String?)
    internal class Cle(val methode: String, val uri: String?, val iv: ByteArray?)
    internal class Segment(val url: String, val cle: Cle?, val sequence: Long, val plage: String?)

    /** Piste de son proposée à part par une liste principale (EXT-X-MEDIA TYPE=AUDIO). */
    class PisteAudio(val url: String, val langue: String, val nom: String, val parDefaut: Boolean, val groupe: String) {
        val libelle: String get() = nom.ifBlank { langue.ifBlank { "Son" } }
    }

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

    /** Qualité d'une liste principale ; [audios] : pistes de son à télécharger à part (vide si le son est dans l'image). */
    class VarianteHls(val url: String, val bande: Long, val hauteur: Int, val audios: List<PisteAudio> = emptyList())

    /** Pistes de son externes d'une liste principale, par groupe. */
    fun pistesAudio(texte: String, base: String): Map<String, List<PisteAudio>> {
        val r = LinkedHashMap<String, MutableList<PisteAudio>>()
        texte.lines().map { it.trim() }.filter { it.startsWith("#EXT-X-MEDIA:") }.forEach { l ->
            val a = attributs(l)
            val uri = a["URI"]
            if (a["TYPE"] == "AUDIO" && !uri.isNullOrBlank()) {
                val g = a["GROUP-ID"] ?: ""
                r.getOrPut(g) { ArrayList() }.add(
                    PisteAudio(resoudre(base, uri), a["LANGUAGE"].orEmpty(), a["NAME"].orEmpty(), a["DEFAULT"] == "YES", g)
                )
            }
        }
        return r
    }

    /**
     * Toutes les qualités d'une liste principale HLS. Quand le son est servi à part (cas fréquent des sites récents),
     * la qualité porte ses pistes de son : image et son seront téléchargés puis réunis.
     */
    fun variantes(texte: String, base: String): List<VarianteHls> {
        val lignes = texte.lines().map { it.trim() }
        val audios = pistesAudio(texte, base)
        val r = ArrayList<VarianteHls>()
        for (i in lignes.indices) {
            if (!lignes[i].startsWith("#EXT-X-STREAM-INF")) continue
            val a = attributs(lignes[i])
            val uri = lignes.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            // Variante sans image (son seul) : écartée.
            val codecs = a["CODECS"].orEmpty()
            if (codecs.isNotEmpty() && !Regex("(?i)avc|hvc|hev|vp0?9|av01|mp4v|dvh").containsMatchIn(codecs) && a["RESOLUTION"] == null) continue
            val hauteur = a["RESOLUTION"]?.substringAfter('x')?.toIntOrNull() ?: 0
            val pistes = a["AUDIO"]?.let { audios[it] }.orEmpty()
            r.add(VarianteHls(resoudre(base, uri), a["BANDWIDTH"]?.toLongOrNull() ?: 0L, hauteur, pistes))
        }
        return r
    }

    /** Ancienne interface : qualités utilisables (image et son, réunis ou à réunir). */
    fun variantesMuxees(texte: String, base: String): List<VarianteHls> = variantes(texte, base)

    /** Piste de son retenue par défaut : celle marquée par défaut, sinon la première. */
    fun audioParDefaut(pistes: List<PisteAudio>): PisteAudio? = pistes.firstOrNull { it.parDefaut } ?: pistes.firstOrNull()

    /** Qualité retenue selon le plafond réglé, avec sa piste de son à part s'il y en a une. */
    private fun choisirVariante(texte: String, base: String): Pair<String, String?> {
        val variantes = variantes(texte, base)
        if (variantes.isEmpty()) throw RefusSite("Flux vidéo vide.")
        val plafond = Reglages.plafondQualite()
        val possibles = variantes.filter { it.hauteur == 0 || it.hauteur <= plafond }.ifEmpty { listOf(variantes.minBy { it.bande }) }
        val v = possibles.maxBy { it.bande }
        return v.url to audioParDefaut(v.audios)?.url
    }

    internal fun lireSegments(texte: String, base: String): Pair<List<Segment>, String?> {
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
        // Téléchargement commencé avec une version précédente : ses morceaux sont repris.
        File(dossier, "morceaux").takeIf { it.isDirectory }?.renameTo(File(dossier, "morceaux-image"))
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
        // Son servi à part : choisi avant le téléchargement, ou retenu ici avec la qualité.
        var audio: String? = t.audio.ifBlank { null }
        if (texte.contains("#EXT-X-STREAM-INF")) {
            val (v, son) = choisirVariante(texte, url)
            url = v
            if (audio == null) audio = son
            texte = Reseau.lireTexte(url, a.referer, a.origine, t.agent, prive = t.prive, cookiesDuSite = a.cookiesDuSite)
        }
        val (segments, init) = lireSegments(texte, url)
        val avecSon = audio != null
        val image = telechargerSegments(
            t, a, segments, init, dossier, "image", ts = init == null,
            libelle = if (avecSon) "Image" else "Morceau", debut = 0f, part = if (avecSon) 0.8f else 1f, avance = avance
        )
        if (audio == null) {
            val nom = "video." + image.extension
            if (!image.renameTo(File(dossier, nom))) throw IOException("assemblage impossible")
            return nom
        }
        val texteSon = Reseau.lireTexte(audio, a.referer, a.origine, t.agent, prive = t.prive, cookiesDuSite = a.cookiesDuSite)
        if (!texteSon.trimStart().startsWith("#EXTM3U")) throw RefusSite("La piste de son n'est pas lisible.")
        val (segmentsSon, initSon) = lireSegments(texteSon, audio)
        // Son « emballé » (morceaux AAC, MP3…) : jamais traité comme du TS.
        val emballe = Regex("(?i)\\.(aac|mp3|ac3|ec3)(\\?|$)").containsMatchIn(segmentsSon.first().url)
        val son = telechargerSegments(
            t, a, segmentsSon, initSon, dossier, "son", ts = initSon == null && !emballe,
            libelle = "Son", debut = 0.8f, part = 0.15f, avance = avance, extension = if (emballe) "aac" else null
        )
        return reunir(image, son, dossier, avance)
    }

    /** Réunit l'image et le son en « video.mp4 » ; les pistes séparées sont ensuite effacées. */
    internal fun reunir(image: File, son: File, dossier: File, avance: Avancement): String {
        val total = image.length() + son.length()
        verifierEspace(dossier, total)
        val sortie = File(dossier, "video.mp4.part")
        sortie.delete()
        avance(0.95f, total, "Assemblage de l'image et du son")
        Assemblage.fusionner(image, son, sortie) { f -> avance(0.95f + 0.05f * f, total, "Assemblage de l'image et du son") }
        val nom = "video.mp4"
        if (!sortie.renameTo(File(dossier, nom))) throw IOException("assemblage impossible")
        image.delete()
        son.delete()
        return nom
    }

    /**
     * Télécharge une liste de morceaux (jusqu'à 12 à la fois selon le réseau, connexions réutilisées, reprise après coupure) et les assemble
     * dans « [nom].ts » ou « [nom].mp4 ». Un fichier déjà assemblé lors d'un essai précédent est repris tel quel.
     */
    internal suspend fun telechargerSegments(
        t: Tache, a: Acces, segments: List<Segment>, init: String?, dossier: File, nom: String, ts: Boolean,
        libelle: String, debut: Float, part: Float, avance: Avancement, extension: String? = null
    ): File {
        val ext = extension ?: if (init != null || !ts) "mp4" else "ts"
        val fini = File(dossier, "$nom.$ext")
        if (fini.isFile && fini.length() > 0 && !File(dossier, "morceaux-$nom").exists()) return fini
        // Liste piégée (des millions de morceaux) : refusée.
        if (segments.isEmpty() || segments.size > 50_000) throw RefusSite("Flux vidéo anormal : téléchargement refusé.")
        val morceaux = File(dossier, "morceaux-$nom").apply { mkdirs() }
        val cles = ConcurrentHashMap<String, ByteArray>()
        val faits = AtomicInteger(morceaux.listFiles()?.count { it.name.endsWith(".seg") } ?: 0)
        val octets = AtomicLong(morceaux.listFiles()?.filter { it.name.endsWith(".seg") }?.sumOf { it.length() } ?: 0L)
        val suivant = AtomicInteger(0)
        val dernier = AtomicLong(0L)
        var erreur: Throwable? = null
        // Avancement octet par octet : même un morceau lent fait bouger le compteur au lieu de le laisser figé.
        fun signaler(enCours: Long) {
            val maintenant = System.currentTimeMillis()
            val avant = dernier.get()
            if (maintenant - avant > 400 && dernier.compareAndSet(avant, maintenant)) {
                avance(debut + part * faits.get() / segments.size, octets.get() + enCours, "$libelle : morceau ${faits.get() + 1} sur ${segments.size}" + Regulateur.etat())
            }
        }
        val enVol = AtomicLong(0L)

        coroutineScope {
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
                            var partiel = 0L
                            try {
                                var donnees = Regulateur.avec {
                                    Reseau.lireOctets(s.url, a.referer, a.origine, t.agent, s.plage, prive = t.prive, cookiesDuSite = a.cookiesDuSite) { n ->
                                        partiel += n
                                        signaler(enVol.addAndGet(n.toLong()))
                                    }
                                }
                                enVol.addAndGet(-partiel); partiel = 0L
                                s.cle?.let { k ->
                                    val uri = k.uri ?: throw RefusSite("Clé du flux introuvable.")
                                    val cle = cles.getOrPut(uri) { Reseau.lireOctets(uri, a.referer, a.origine, t.agent, prive = t.prive, cookiesDuSite = a.cookiesDuSite) }
                                    if (cle.size != 16) throw RefusSite("Clé du flux refusée par le site.")
                                    donnees = dechiffrer(donnees, cle, k.iv ?: ivSequence(s.sequence))
                                }
                                if (ts) donnees = nettoyerTs(donnees)
                                if (i % 200 == 0) verifierEspace(dossier, 0L)
                                val tmp = File(morceaux, "%06d.part".format(i))
                                tmp.writeBytes(donnees)
                                if (!tmp.renameTo(fichier)) throw IOException("écriture impossible")
                                octets.addAndGet(donnees.size.toLong())
                                val n = faits.incrementAndGet()
                                avance(debut + part * n / segments.size, octets.get() + enVol.get(), "$libelle : morceau $n sur ${segments.size}" + Regulateur.etat())
                                break
                            } catch (e: RefusSite) {
                                enVol.addAndGet(-partiel)
                                if (++essai >= 3) { erreur = e; break }
                                delay(1500L * essai)
                            } catch (e: IOException) {
                                enVol.addAndGet(-partiel)
                                // Réseau faible : moins de morceaux à la fois, attente de plus en plus longue.
                                Regulateur.echec()
                                if (++essai >= 8) { erreur = e; break }
                                delay(minOf(10_000L, 1500L * essai))
                            }
                        }
                    }
                }
            }
        }
        erreur?.let { throw it }

        avance(debut + part, octets.get(), "Assemblage : $libelle")
        val sortie = File(dossier, "$nom.$ext.part")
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
        if (!sortie.renameTo(fini)) throw IOException("assemblage impossible")
        morceaux.deleteRecursively()
        return fini
    }
}

internal fun verifierEspace(dossier: File, besoin: Long) {
    val libre = dossier.usableSpace
    if (libre < besoin + 200L * 1024 * 1024) throw RefusSite("Espace insuffisant sur le téléphone.")
}

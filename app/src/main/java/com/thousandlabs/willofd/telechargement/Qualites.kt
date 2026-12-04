package com.thousandlabs.willofd.telechargement

import com.thousandlabs.willofd.donnees.Reglages
import java.net.URL

/** Qualité proposée au téléchargement : adresse à télécharger, genre, hauteur d'image (0 si inconnue), débit. */
data class OptionQualite(
    val url: String, val genre: GenreMedia, val hauteur: Int, val bande: Long, val referer: String, val origine: String,
    /** DASH : identifiant de la qualité d'image. */
    val piste: String = "",
    /** Pistes de son servies à part (HLS : adresse de la liste ; DASH : identifiant) ; vide si le son est dans l'image. */
    val audios: List<MoteurHls.PisteAudio> = emptyList()
) {
    val libelle: String
        get() {
            val h = if (hauteur > 0) "${hauteur}p" else "Qualité du site"
            val d = if (bande > 0) " · " + String.format(java.util.Locale.FRANCE, "%.1f Mb/s", bande / 1_000_000.0) else ""
            return h + d
        }
}

/**
 * Recherche des qualités disponibles pour une vidéo repérée.
 * Le lecteur d'un site démarre souvent en basse qualité : le flux repéré en dernier est alors celui en 360p.
 * On remonte donc à la liste principale du flux (toutes les qualités), ou on cherche les variantes d'un fichier direct.
 */
object Qualites {
    private val R_HAUTEUR = Regex("""(?i)(?<![0-9])(2160|1440|1080|720|540|480|360|240|144)(?:p|_|-|/|\.|x|$)""")

    fun hauteurDansAdresse(url: String): Int =
        R_HAUTEUR.findAll(url.substringBefore('?')).map { it.groupValues[1].toInt() }.lastOrNull() ?: 0

    internal fun origineDe(o: String): String =
        if (o.startsWith("http") && o.count { it == '/' } > 2) runCatching { URL(o).let { "${it.protocol}://${it.authority}" } }.getOrDefault("") else o

    /** Raison affichée quand une seule qualité est trouvée (null si plusieurs). */
    @Volatile private var raison: String? = null

    /** Qualités trouvées, et la raison quand il n'y en a qu'une. Bloquant (réseau) : hors du fil principal. */
    class ResultatQualites(val options: List<OptionQualite>, val raison: String?)

    fun analyserAvecRaison(m: MediaDetecte, autres: List<MediaDetecte>, agent: String, prive: Boolean): ResultatQualites {
        raison = null
        val options = analyser(m, autres, agent, prive)
        return ResultatQualites(options, if (options.size <= 1) raison ?: raisonParDefaut(m) else null)
    }

    private fun raisonParDefaut(m: MediaDetecte): String = when (m.genre) {
        GenreMedia.DIRECT -> "Le site ne propose ce fichier qu'en une seule taille."
        else -> "Le site n'annonce qu'une seule qualité pour ce flux."
    }

    /** Bloquant (réseau) : à appeler hors du fil principal. Liste triée de la meilleure à la plus faible. */
    fun analyser(m: MediaDetecte, autres: List<MediaDetecte>, agent: String, prive: Boolean): List<OptionQualite> {
        val options = when (m.genre) {
            GenreMedia.HLS -> runCatching { hls(m, autres, agent, prive) }.getOrDefault(emptyList())
            GenreMedia.DIRECT -> runCatching { directs(m, autres, agent, prive) }.getOrDefault(emptyList())
            GenreMedia.DASH -> runCatching { dash(m, agent, prive) }.getOrDefault(emptyList())
            else -> emptyList()
        }
        val tri = options.distinctBy { it.url + "|" + it.piste }
            .sortedWith(compareByDescending<OptionQualite> { it.hauteur }.thenByDescending { it.bande })
        return tri.ifEmpty { listOf(OptionQualite(m.url, m.genre, hauteurDansAdresse(m.url), 0, m.referer, origineDe(m.origine))) }
    }

    // ------------------------------------------------------------------ DASH

    private fun dash(m: MediaDetecte, agent: String, prive: Boolean): List<OptionQualite> {
        val origine = origineDe(m.origine)
        fun essai(cookiesDuSite: Boolean) = runCatching {
            Reseau.lireTexte(m.url, m.referer.ifBlank { null }, origine.ifBlank { null }, agent, prive = prive, cookiesDuSite = cookiesDuSite)
        }.getOrNull()?.takeIf { it.contains("<MPD") }
        val texte = essai(false) ?: essai(true)
        if (texte == null) {
            raison = "Le manifeste de la vidéo n'a pas pu être lu : le site en refuse l'accès hors de son lecteur."
            return emptyList()
        }
        val man = runCatching { Dash.lire(texte, m.url) }.getOrNull() ?: run {
            raison = "Le manifeste de la vidéo est illisible."
            return emptyList()
        }
        if (man.protege) { raison = "Cette vidéo est protégée (DRM) : son téléchargement est impossible."; return emptyList() }
        if (man.direct) { raison = "Diffusion en direct : seul un épisode ou un film complet peut être téléchargé."; return emptyList() }
        val defaut = Dash.choisirAudio(man, "")
        val audios = man.audios
            .groupBy { it.langue + "|" + it.nom }
            .map { (_, l) -> l.maxBy { it.bande } }
            .map { MoteurHls.PisteAudio(it.id, it.langue, it.nom, it == defaut, "") }
        // Une option par hauteur d'image : la plus riche à hauteur égale.
        return man.videos.groupBy { it.hauteur }.map { (_, l) -> l.maxBy { it.bande } }.map { r ->
            OptionQualite(m.url, GenreMedia.DASH, r.hauteur, r.bande, m.referer, origine, piste = r.id, audios = audios)
        }
    }

    /** Option proposée par défaut selon le réglage : la meilleure sous le plafond, sinon la plus faible. */
    fun parDefaut(options: List<OptionQualite>): OptionQualite? {
        if (options.isEmpty()) return null
        val plafond = Reglages.plafondQualite()
        val connues = options.filter { it.hauteur > 0 }
        if (connues.isEmpty()) return options.first()
        return connues.filter { it.hauteur <= plafond }.maxByOrNull { it.hauteur * 10_000_000L + it.bande / 1000 }
            ?: connues.minBy { it.hauteur }
    }

    // ------------------------------------------------------------------ HLS

    internal fun lire(url: String, referer: String, origine: String, agent: String, prive: Boolean): String? {
        fun essai(cookiesDuSite: Boolean) = runCatching {
            Reseau.lireTexte(url, referer.ifBlank { null }, origine.ifBlank { null }, agent, prive = prive, cookiesDuSite = cookiesDuSite)
        }.getOrNull()?.takeIf { it.trimStart().startsWith("#EXTM3U") }
        // Certains serveurs vidéo refusent la liste sans leurs propres cookies : second essai avec ceux-ci.
        return essai(false) ?: essai(true)
    }

    /** Adresses habituelles de la liste principale, à côté d'une liste d'une seule qualité (…/720/index.m3u8 → …/master.m3u8). */
    private fun principalesProbables(url: String): List<String> {
        val chemin = url.substringBefore('?')
        val requete = url.removePrefix(chemin)
        val dossier = chemin.substringBeforeLast('/')
        val parent = dossier.substringBeforeLast('/')
        val noms = listOf("master.m3u8", "playlist.m3u8", "index.m3u8")
        return (noms.map { "$dossier/$it$requete" } + if (parent.count { it == '/' } >= 3) noms.take(2).map { "$parent/$it$requete" } else emptyList())
            .filter { it.substringBefore('?') != chemin }
    }

    private fun hls(m: MediaDetecte, autres: List<MediaDetecte>, agent: String, prive: Boolean): List<OptionQualite> {
        val origine = origineDe(m.origine)
        val texte = lire(m.url, m.referer, origine, agent, prive) ?: run {
            raison = "La liste du flux n'a pas pu être lue : le site en refuse l'accès hors de son lecteur."
            return emptyList()
        }
        if (texte.contains("#EXT-X-STREAM-INF")) return variantes(texte, m.url, m.referer, origine)

        // Liste d'une seule qualité : on cherche la liste principale parmi les autres flux repérés sur la page.
        val sansQuery = m.url.substringBefore('?')
        val candidats = autres.filter { it.genre == GenreMedia.HLS && it.url != m.url }.take(8)
        var meilleure: List<OptionQualite> = emptyList()
        for (a in candidats) {
            val o2 = origineDe(a.origine)
            val t = lire(a.url, a.referer, o2, agent, prive) ?: continue
            if (!t.contains("#EXT-X-STREAM-INF")) continue
            val v = variantes(t, a.url, a.referer, o2)
            // La bonne liste principale contient la qualité repérée ; sinon, on garde la première trouvée.
            if (v.any { it.url.substringBefore('?') == sansQuery }) return v
            if (meilleure.isEmpty()) meilleure = v
        }
        if (meilleure.isNotEmpty()) return meilleure
        // Aucune liste principale repérée sur la page : on essaie ses adresses habituelles.
        for (essai in principalesProbables(m.url)) {
            val t = lire(essai, m.referer, origine, agent, prive) ?: continue
            if (!t.contains("#EXT-X-STREAM-INF")) continue
            val v = variantes(t, essai, m.referer, origine)
            if (v.size > 1) return v
        }
        raison = "Le lecteur du site n'a chargé qu'une seule qualité, et la liste complète n'a pas été trouvée. " +
            "Lancez la lecture, changez la qualité dans le lecteur du site, puis rouvrez les téléchargements."
        return listOf(OptionQualite(m.url, GenreMedia.HLS, hauteurDansAdresse(m.url), 0, m.referer, origine))
    }

    private fun variantes(texte: String, base: String, referer: String, origine: String): List<OptionQualite> =
        MoteurHls.variantes(texte, base).map { OptionQualite(it.url, GenreMedia.HLS, it.hauteur, it.bande, referer, origine, audios = it.audios) }

    // ------------------------------------------------------------------ Fichiers directs

    private fun existe(url: String, referer: String, origine: String, agent: String, prive: Boolean): Boolean = runCatching {
        val c = Reseau.ouvrir(url, referer.ifBlank { null }, origine.ifBlank { null }, agent, "bytes=0-0", delai = 8_000, prive = prive)
        try {
            c.responseCode in 200..299 && !Replis.estHtml(c) && (c.contentType?.let { it.startsWith("video/") || it.contains("octet-stream") || it.contains("mp4") } ?: true)
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    private fun directs(m: MediaDetecte, autres: List<MediaDetecte>, agent: String, prive: Boolean): List<OptionQualite> {
        val origine = origineDe(m.origine)
        val liste = ArrayList<OptionQualite>()
        liste.add(OptionQualite(m.url, GenreMedia.DIRECT, m.hauteur.takeIf { it > 0 } ?: hauteurDansAdresse(m.url), 0, m.referer, origine))
        // Autres fichiers de la même vidéo sur la page (le site en propose souvent plusieurs tailles),
        // y compris les sources étiquetées par le lecteur (« 480p », « 720p »…), même sur un autre serveur.
        autres.filter { it.genre == GenreMedia.DIRECT && it.url != m.url && (it.hote == m.hote || it.hauteur > 0) }.take(10).forEach {
            val h = it.hauteur.takeIf { x -> x > 0 } ?: hauteurDansAdresse(it.url)
            if (h > 0) liste.add(OptionQualite(it.url, GenreMedia.DIRECT, h, 0, it.referer, origineDe(it.origine)))
        }
        // Le lecteur a annoncé plusieurs sources HLS : on les propose aussi (meilleure qualité possible).
        autres.filter { it.genre == GenreMedia.HLS && it.referer == m.referer }.take(3).forEach { a ->
            val o2 = origineDe(a.origine)
            val t = lire(a.url, a.referer, o2, agent, prive) ?: return@forEach
            if (t.contains("#EXT-X-STREAM-INF")) liste.addAll(variantes(t, a.url, a.referer, o2))
        }
        // Adresse qui trahit sa hauteur (« 360p », « _360. », « /360/ ») : on essaie les qualités supérieures.
        val h = hauteurDansAdresse(m.url)
        if (h in 1..719) {
            val chemin = m.url.substringBefore('?')
            val reste = m.url.removePrefix(chemin)
            listOf(1080, 720, 480).filter { it > h }.forEach { cible ->
                val idx = chemin.lastIndexOf(h.toString())
                if (idx < 0) return@forEach
                val essai = chemin.substring(0, idx) + cible + chemin.substring(idx + h.toString().length) + reste
                if (liste.none { it.url == essai } && existe(essai, m.referer, origine, agent, prive)) {
                    liste.add(OptionQualite(essai, GenreMedia.DIRECT, cible, 0, m.referer, origine))
                }
            }
        }
        return liste
    }
}

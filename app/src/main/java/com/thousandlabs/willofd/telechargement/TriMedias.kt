package com.thousandlabs.willofd.telechargement

import com.thousandlabs.willofd.protection.Bloqueur

/**
 * Tri des vidéos repérées sur une page : la vraie vidéo d'un côté ; de l'autre, les éléments que l'on ne veut
 * presque jamais (publicités, aperçus, bandes-annonces, et morceaux d'un même flux : chaque qualité et la piste
 * de son d'une vidéo HLS apparaissent sinon comme des vidéos à part).
 */
object TriMedias {

    class Organisation(val principales: List<MediaDetecte>, val secondaires: List<MediaDetecte>)

    private val PUB = Regex(
        "(?i)(^|[/._?=&-])(ads?|adserver|adv|advert\\w*|pubs?|preroll|midroll|postroll|vast|vpaid|imasdk|doubleclick|" +
            "sponsor\\w*|promo\\w*|banner|teaser|preview|thumbs?|sprite|trailer|intro)([/._?=&-]|$)"
    )

    private fun cle(url: String) = url.substringBefore('#').substringBefore('?')

    /** Publicité ou aperçu probable : mots révélateurs, domaine de publicité, ou fichier minuscule. */
    fun suspect(m: MediaDetecte): Boolean =
        PUB.containsMatchIn(m.url.substringBefore('#')) ||
            runCatching { Bloqueur.domaineBloque(m.url) }.getOrDefault(false) ||
            (m.genre == GenreMedia.DIRECT && m.taille in 1..2_000_000L)

    /** Bloquant (lecture des listes HLS) : à appeler hors du fil principal. */
    fun organiser(medias: List<MediaDetecte>, agent: String, prive: Boolean): Organisation {
        if (medias.size <= 1) return Organisation(medias, emptyList())
        // Listes principales HLS : leurs qualités et pistes de son ne sont pas des vidéos à part.
        val enfants = HashSet<String>()
        medias.filter { it.genre == GenreMedia.HLS }.take(10).forEach { m ->
            val t = Qualites.lire(m.url, m.referer, Qualites.origineDe(m.origine), agent, prive) ?: return@forEach
            if (!t.contains("#EXT-X-STREAM-INF")) return@forEach
            MoteurHls.variantes(t, m.url).forEach { v ->
                enfants.add(cle(v.url))
                v.audios.forEach { a -> enfants.add(cle(a.url)) }
            }
            MoteurHls.pistesAudio(t, m.url).values.flatten().forEach { a -> enfants.add(cle(a.url)) }
        }
        val (morceaux, autres) = medias.partition { cle(it.url) in enfants }
        val (douteux, bons) = autres.partition { suspect(it) }
        // Tout semble douteux : rien n'est caché, mieux vaut trop que rien.
        if (bons.isEmpty()) return Organisation(autres.ifEmpty { medias }, if (autres.isEmpty()) emptyList() else morceaux)
        return Organisation(bons, douteux + morceaux)
    }
}

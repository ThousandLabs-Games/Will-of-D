package com.thousandlabs.willofd.navigateur

import org.json.JSONArray

/**
 * Élément de Rio Poneglyph à retrouver et retélécharger : l'onglet ouvert pour lui le garde en mémoire,
 * afin que le nouveau téléchargement remplace l'ancien dans Rio Poneglyph au lieu de créer un doublon.
 */
data class Remplacement(
    val cle: String,
    val titre: String,
    val serie: String,
    val numero: Double,
    val pages: Boolean
)

/** Demande reçue de Rio Poneglyph : page d'origine si elle est connue, sinon texte de recherche. */
data class DemandeRetelechargement(
    val remplacement: Remplacement,
    val source: String,
    val recherche: String
)

object Retelechargement {
    /** Plafond : une demande ne peut pas ouvrir des centaines d'onglets. */
    const val MAX = 30

    private val enAttente = ArrayList<DemandeRetelechargement>()

    /** Lecture défensive : champs bornés, adresses web uniquement, au plus [MAX] éléments. */
    fun lire(texte: String): List<DemandeRetelechargement> {
        val a = runCatching { JSONArray(texte) }.getOrNull() ?: return emptyList()
        val sortie = ArrayList<DemandeRetelechargement>()
        for (i in 0 until minOf(a.length(), MAX)) {
            val o = a.optJSONObject(i) ?: continue
            val source = o.optString("source").trim().take(4096)
                .takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()
            val recherche = o.optString("recherche").replace(Regex("\\s+"), " ").trim().take(300)
            if (source.isEmpty() && recherche.isEmpty()) continue
            val cle = o.optString("cle").take(300).takeIf { c -> c.all { it.code >= 32 } }.orEmpty()
            sortie.add(
                DemandeRetelechargement(
                    Remplacement(
                        cle = cle,
                        titre = o.optString("titre").take(160),
                        serie = o.optString("serie").take(120),
                        numero = o.optDouble("numero", -1.0).takeUnless { it.isNaN() || it.isInfinite() } ?: -1.0,
                        pages = o.optString("type") == "pages"
                    ),
                    source,
                    recherche
                )
            )
        }
        return sortie
    }

    @Synchronized
    fun mettreEnAttente(liste: List<DemandeRetelechargement>) {
        enAttente.addAll(liste)
        while (enAttente.size > MAX) enAttente.removeAt(0)
    }

    @Synchronized
    fun prendre(): List<DemandeRetelechargement> {
        val l = enAttente.toList()
        enAttente.clear()
        return l
    }

    /**
     * Ouvre un onglet par demande : la page d'origine, sinon une recherche construite à partir des informations
     * de l'élément. Renvoie le nombre d'onglets ouverts.
     */
    fun ouvrir(demandes: List<DemandeRetelechargement>): Int {
        var n = 0
        demandes.forEachIndexed { i, d ->
            val url = (if (d.source.isNotEmpty()) Navigateur.versUrl(d.source) else null)
                ?: Navigateur.versUrl(d.recherche) ?: return@forEachIndexed
            val o = Navigateur.nouvelOnglet(url, selectionner = i == 0)
            o.remplacement = d.remplacement.takeIf { it.cle.isNotBlank() }
            n++
        }
        return n
    }
}

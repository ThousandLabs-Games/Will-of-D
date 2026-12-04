package com.thousandlabs.willofd.telechargement

import org.json.JSONArray
import org.json.JSONObject

enum class EtatTache { ATTENTE, EN_COURS, PAUSE, ECHEC }

/** Téléchargement en file d'attente ou en cours. Une fois terminé, il devient un élément du dépôt. */
data class Tache(
    val id: String,
    val pages: Boolean,
    val titre: String,
    val serie: String,
    val numero: Double,
    val partie: Int,
    val cleSerie: String,
    val cleElement: String,
    val sens: String,
    val agent: String,
    // Vidéo
    val url: String = "",
    val genreMedia: GenreMedia = GenreMedia.DIRECT,
    val referer: String = "",
    val origine: String = "",
    /** Son servi à part : liste HLS de la piste de son, ou identifiant de la piste DASH ; vide sinon. */
    val audio: String = "",
    /** DASH : identifiant de la qualité d'image choisie. */
    val piste: String = "",
    // Pages
    val images: List<String> = emptyList(),
    /** Pages : pour chaque planche, ses autres versions connues (comparées au téléchargement). */
    val variantes: List<List<String>> = emptyList(),
    /** Pages : présentation des planches sur le site (JSON aligné sur [images]), vide si inconnue. */
    val miseEnPage: String = "",
    val pageUrl: String = "",
    val ongletId: Long = -1L,
    /** Lancé depuis un onglet privé : utilise les cookies de l'espace privé, jamais ceux des onglets normaux. */
    val prive: Boolean = false,
    /** Pages : l'utilisateur a choisi de garder les pages obtenues même s'il en manque. */
    val accepterIncomplet: Boolean = false,
    /** Retéléchargement demandé par Rio Poneglyph : clé de l'élément à remplacer, sinon vide. */
    val remplace: String = "",
    /** Pages : nombre de pages qui n'ont pas pu être récupérées au dernier essai. */
    val manquantes: Int = 0,
    // Suivi
    val etat: EtatTache = EtatTache.ATTENTE,
    val progression: Float = 0f,
    val octets: Long = 0L,
    val detail: String = "En attente",
    val cree: Long = System.currentTimeMillis()
) {
    fun versJson(): JSONObject = JSONObject().apply {
        put("id", id); put("pages", pages); put("titre", titre); put("serie", serie); put("numero", numero)
        put("partie", partie); put("cle_serie", cleSerie); put("cle_element", cleElement); put("sens", sens)
        put("agent", agent); put("url", url); put("genre", genreMedia.name); put("referer", referer); put("origine", origine); put("audio", audio); put("piste", piste)
        put("images", JSONArray(images)); put("variantes", JSONArray(variantes.map { JSONArray(it) })); put("mise_en_page", miseEnPage); put("page", pageUrl); put("onglet", ongletId); put("prive", prive)
        put("incomplet_ok", accepterIncomplet); put("remplace", remplace); put("manquantes", manquantes)
        put("etat", etat.name); put("progression", progression.toDouble()); put("octets", octets); put("detail", detail); put("cree", cree)
    }

    companion object {
        fun depuisJson(o: JSONObject): Tache {
            val im = o.optJSONArray("images") ?: JSONArray()
            val va = o.optJSONArray("variantes") ?: JSONArray()
            return Tache(
                id = o.getString("id"),
                pages = o.optBoolean("pages"),
                titre = o.optString("titre"),
                serie = o.optString("serie"),
                numero = o.optDouble("numero", -1.0),
                partie = o.optInt("partie"),
                cleSerie = o.optString("cle_serie"),
                cleElement = o.optString("cle_element"),
                sens = o.optString("sens"),
                agent = o.optString("agent"),
                url = o.optString("url"),
                genreMedia = runCatching { GenreMedia.valueOf(o.optString("genre")) }.getOrDefault(GenreMedia.DIRECT),
                referer = o.optString("referer"),
                origine = o.optString("origine"),
                audio = o.optString("audio"),
                piste = o.optString("piste"),
                images = List(im.length()) { im.getString(it) },
                miseEnPage = o.optString("mise_en_page"),
                variantes = List(va.length()) { k ->
                    val l = va.optJSONArray(k) ?: JSONArray()
                    List(l.length()) { l.optString(it) }.filter { it.isNotBlank() }
                },
                pageUrl = o.optString("page"),
                ongletId = o.optLong("onglet", -1L),
                prive = o.optBoolean("prive", false),
                accepterIncomplet = o.optBoolean("incomplet_ok", false),
                remplace = o.optString("remplace"),
                manquantes = o.optInt("manquantes", 0),
                etat = runCatching { EtatTache.valueOf(o.optString("etat")) }.getOrDefault(EtatTache.ATTENTE),
                progression = o.optDouble("progression", 0.0).toFloat(),
                octets = o.optLong("octets"),
                detail = o.optString("detail"),
                cree = o.optLong("cree", System.currentTimeMillis())
            )
        }
    }
}

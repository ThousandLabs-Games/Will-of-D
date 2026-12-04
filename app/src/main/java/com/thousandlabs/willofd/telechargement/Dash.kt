package com.thousandlabs.willofd.telechargement

import android.util.Xml
import com.thousandlabs.willofd.donnees.Reglages
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.URL

/** Une qualité (image) ou une piste de son d'un manifeste DASH, avec la liste de ses morceaux. */
class RepresentationDash(
    val id: String,
    val video: Boolean,
    val bande: Long,
    val hauteur: Int,
    val langue: String,
    val nom: String,
    val mime: String,
    /** Fichier d'initialisation, puis morceaux ; ou [fichierUnique] quand la piste tient en un seul fichier. */
    val init: String?,
    val morceaux: List<String>,
    val plages: List<String?>,
    val fichierUnique: String?
)

/** Manifeste DASH (.mpd) lu : pistes d'image et de son, protection éventuelle, diffusion en direct. */
class ManifesteDash(val representations: List<RepresentationDash>, val protege: Boolean, val direct: Boolean) {
    val videos get() = representations.filter { it.video }
    val audios get() = representations.filter { !it.video }
}

/**
 * Lecture des manifestes DASH : modèles de morceaux (« $Number$ », « $Time$ », chronologie), listes de morceaux,
 * pistes en un seul fichier. Seule la première période est retenue (les suivantes sont souvent des publicités).
 */
object Dash {
    private const val MAX_MORCEAUX = 50_000

    private class Modele(
        val media: String?, val initialisation: String?, val debut: Long, val echelle: Long, val duree: Long,
        val chronologie: List<Triple<Long?, Long, Int>>
    )

    private fun resoudre(base: String, chemin: String): String = URL(URL(base), chemin.trim()).toString()

    /** Durée ISO 8601 (« PT1H2M3.5S ») en secondes. */
    fun secondes(iso: String?): Double {
        if (iso.isNullOrBlank()) return 0.0
        val m = Regex("P(?:(\\d+)D)?T?(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?").find(iso) ?: return 0.0
        val (j, h, mi, s) = m.destructured
        return (j.toDoubleOrNull() ?: 0.0) * 86400 + (h.toDoubleOrNull() ?: 0.0) * 3600 + (mi.toDoubleOrNull() ?: 0.0) * 60 + (s.toDoubleOrNull() ?: 0.0)
    }

    private fun remplir(modele: String, id: String, bande: Long, numero: Long, temps: Long): String =
        Regex("\\$(RepresentationID|Number|Time|Bandwidth)(%0(\\d+)d)?\\$|\\$\\$").replace(modele) { m ->
            if (m.value == "$$") return@replace "$"
            val v = when (m.groupValues[1]) {
                "RepresentationID" -> return@replace id
                "Number" -> numero
                "Time" -> temps
                else -> bande
            }
            val largeur = m.groupValues[3].toIntOrNull()
            if (largeur != null) v.toString().padStart(largeur, '0') else v.toString()
        }

    fun lire(texte: String, adresse: String): ManifesteDash {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(StringReader(texte))

        var direct = false
        var protege = false
        var dureeTotale = 0.0
        var periodes = 0
        val bases = ArrayList<String>().apply { add(adresse) }
        var texteBase: StringBuilder? = null
        // Contexte de l'ensemble en cours (AdaptationSet) et de la représentation en cours.
        var asMime = ""; var asType = ""; var asLangue = ""; var asNom = ""
        var asModele: Modele? = null
        var rep: MutableMap<String, String>? = null
        var repModele: Modele? = null
        var repBase: String? = null
        var listeInit: String? = null
        val listeMorceaux = ArrayList<Pair<String, String?>>()
        var baseUniqueInit: String? = null
        var modeleEnCours: MutableMap<String, String>? = null
        var chronologie: ArrayList<Triple<Long?, Long, Int>>? = null
        var dansListe = false
        val sortie = ArrayList<RepresentationDash>()
        var ignorer = false

        fun attrs(): MutableMap<String, String> {
            val m = HashMap<String, String>()
            for (i in 0 until p.attributeCount) m[p.getAttributeName(i).substringAfter(':')] = p.getAttributeValue(i)
            return m
        }

        fun creerModele(a: Map<String, String>, parent: Modele?): Modele = Modele(
            media = a["media"] ?: parent?.media,
            initialisation = a["initialization"] ?: parent?.initialisation,
            debut = a["startNumber"]?.toLongOrNull() ?: parent?.debut ?: 1L,
            echelle = a["timescale"]?.toLongOrNull()?.takeIf { it > 0 } ?: parent?.echelle ?: 1L,
            duree = a["duration"]?.toLongOrNull() ?: parent?.duree ?: 0L,
            chronologie = parent?.chronologie ?: emptyList()
        )

        fun terminerRepresentation() {
            val r = rep ?: return
            val id = r["id"].orEmpty()
            val bande = r["bandwidth"]?.toLongOrNull() ?: 0L
            val mime = r["mimeType"] ?: asMime
            val codecs = r["codecs"].orEmpty()
            val video = mime.startsWith("video") || asType == "video" || r["height"] != null ||
                Regex("(?i)^(avc|hvc|hev|vp0?9|av01)").containsMatchIn(codecs)
            val audio = mime.startsWith("audio") || asType == "audio" || Regex("(?i)^(mp4a|opus|ac-3|ec-3|vorbis)").containsMatchIn(codecs)
            if (!video && !audio) return
            val base = repBase ?: bases.last()
            val modele = repModele ?: asModele
            var init: String? = null
            val morceaux = ArrayList<String>()
            val plages = ArrayList<String?>()
            var unique: String? = null
            when {
                listeMorceaux.isNotEmpty() -> {
                    init = listeInit?.let { resoudre(base, it) }
                    listeMorceaux.take(MAX_MORCEAUX).forEach { (u, pl) -> morceaux.add(resoudre(base, u)); plages.add(pl?.let { "bytes=$it" }) }
                }
                modele?.media != null -> {
                    val m = modele.media!!
                    init = modele.initialisation?.let { resoudre(base, remplir(it, id, bande, 0, 0)) }
                    if (modele!!.chronologie.isNotEmpty()) {
                        var temps = 0L
                        var numero = modele.debut
                        val fin = (dureeTotale * modele.echelle).toLong()
                        for ((t, d, r0) in modele.chronologie) {
                            if (t != null) temps = t
                            val repetitions = if (r0 >= 0) r0 else if (d > 0 && fin > temps) ((fin - temps + d - 1) / d - 1).toInt() else 0
                            for (k in 0..repetitions) {
                                if (morceaux.size >= MAX_MORCEAUX) break
                                morceaux.add(resoudre(base, remplir(m, id, bande, numero, temps))); plages.add(null)
                                temps += d; numero++
                            }
                        }
                    } else if (modele.duree > 0 && dureeTotale > 0) {
                        val n = Math.ceil(dureeTotale * modele.echelle / modele.duree).toLong().coerceIn(1, MAX_MORCEAUX.toLong())
                        for (k in 0 until n) {
                            morceaux.add(resoudre(base, remplir(m, id, bande, modele.debut + k, k * modele.duree))); plages.add(null)
                        }
                    }
                }
                // Piste en un seul fichier, seulement si une adresse propre lui est donnée (jamais le manifeste lui-même).
                else -> if (base != adresse) unique = base
            }
            if (unique == null && morceaux.isEmpty()) return
            sortie.add(
                RepresentationDash(
                    id = id, video = video, bande = bande, hauteur = r["height"]?.toIntOrNull() ?: 0,
                    langue = r["lang"] ?: asLangue, nom = r["label"] ?: asNom, mime = mime,
                    init = init, morceaux = morceaux, plages = plages, fichierUnique = unique
                )
            )
        }

        var profondeurBase = IntArray(0)
        var niveau = 0
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG) {
                niveau++
                val nom = p.name.substringAfter(':')
                if (ignorer && nom != "Period") continue
                when (nom) {
                    "MPD" -> {
                        val a = attrs()
                        direct = a["type"] == "dynamic"
                        dureeTotale = secondes(a["mediaPresentationDuration"])
                    }
                    "Period" -> {
                        periodes++
                        ignorer = periodes > 1
                        if (!ignorer) attrs()["duration"]?.let { d -> secondes(d).takeIf { it > 0 }?.let { dureeTotale = it } }
                    }
                    "BaseURL" -> texteBase = StringBuilder()
                    "AdaptationSet" -> {
                        val a = attrs()
                        asMime = a["mimeType"].orEmpty(); asType = a["contentType"].orEmpty(); asLangue = a["lang"].orEmpty(); asNom = a["label"].orEmpty()
                        asModele = null
                        profondeurBase += bases.size
                    }
                    "ContentProtection" -> protege = true
                    "Label" -> if (rep == null) asNom = runCatching { p.nextText() }.getOrDefault(asNom).also { niveau-- }
                    "Representation" -> {
                        rep = attrs(); repModele = null; repBase = null; listeInit = null; listeMorceaux.clear()
                        profondeurBase += bases.size
                    }
                    "SegmentTemplate" -> {
                        val a = attrs()
                        if (rep != null) repModele = creerModele(a, asModele) else asModele = creerModele(a, null)
                        modeleEnCours = a
                    }
                    "SegmentTimeline" -> chronologie = ArrayList()
                    "S" -> chronologie?.let { c ->
                        val a = attrs()
                        c.add(Triple(a["t"]?.toLongOrNull(), a["d"]?.toLongOrNull() ?: 0L, a["r"]?.toIntOrNull() ?: 0))
                    }
                    "SegmentList" -> dansListe = true
                    "Initialization" -> if (dansListe) listeInit = attrs()["sourceURL"] else baseUniqueInit = attrs()["sourceURL"]
                    "SegmentURL" -> if (dansListe) { val a = attrs(); a["media"]?.let { listeMorceaux.add(it to a["mediaRange"]) } ?: a["mediaRange"]?.let { listeMorceaux.add("" to it) } }
                }
            } else if (ev == XmlPullParser.TEXT) {
                texteBase?.append(p.text)
            } else if (ev == XmlPullParser.END_TAG) {
                niveau--
                val nom = p.name.substringAfter(':')
                if (ignorer && nom != "Period") continue
                when (nom) {
                    "BaseURL" -> {
                        val b = texteBase?.toString()?.trim().orEmpty()
                        texteBase = null
                        if (b.isNotEmpty()) {
                            val absolue = resoudre(bases.last(), b)
                            if (rep != null) repBase = absolue else bases.add(absolue)
                        }
                    }
                    "SegmentTimeline" -> {
                        val c = chronologie ?: emptyList()
                        if (rep != null) repModele = repModele?.let { Modele(it.media, it.initialisation, it.debut, it.echelle, it.duree, c) }
                        else asModele = asModele?.let { Modele(it.media, it.initialisation, it.debut, it.echelle, it.duree, c) }
                        chronologie = null
                    }
                    "SegmentTemplate" -> modeleEnCours = null
                    "SegmentList" -> dansListe = false
                    "Representation" -> {
                        terminerRepresentation()
                        rep = null
                        profondeurBase.lastOrNull()?.let { n -> while (bases.size > n) bases.removeAt(bases.lastIndex) }
                        profondeurBase = profondeurBase.copyOf(profondeurBase.size - 1)
                    }
                    "AdaptationSet" -> {
                        profondeurBase.lastOrNull()?.let { n -> while (bases.size > n) bases.removeAt(bases.lastIndex) }
                        profondeurBase = profondeurBase.copyOf(profondeurBase.size - 1)
                        asModele = null
                    }
                }
            }
        }
        return ManifesteDash(sortie, protege, direct)
    }

    /** Qualité d'image retenue : celle demandée, sinon la meilleure sous le plafond réglé. */
    fun choisirVideo(m: ManifesteDash, id: String): RepresentationDash? =
        m.videos.firstOrNull { it.id == id && id.isNotEmpty() } ?: run {
            val plafond = Reglages.plafondQualite()
            m.videos.filter { it.hauteur == 0 || it.hauteur <= plafond }.maxByOrNull { it.bande } ?: m.videos.minByOrNull { it.bande }
        }

    /** Son retenu : celui demandé, sinon le meilleur dans la langue la plus fréquente (souvent la version d'origine). */
    fun choisirAudio(m: ManifesteDash, id: String): RepresentationDash? =
        m.audios.firstOrNull { it.id == id && id.isNotEmpty() } ?: m.audios.maxByOrNull { it.bande }
}

/** Téléchargement d'une vidéo DASH : image et son séparés, puis réunis en MP4. */
object MoteurDash {
    private const val BLOC = 4L * 1024 * 1024

    suspend fun telecharger(t: Tache, dossier: File, avance: Avancement): String {
        avance(null, 0L, "Lecture du manifeste DASH")
        var texte = ""
        var a = Acces.liste(t).first()
        var refus: Exception? = null
        for (essai in Acces.liste(t)) {
            val lu = try {
                Reseau.lireTexte(t.url, essai.referer, essai.origine, t.agent, prive = t.prive, cookiesDuSite = essai.cookiesDuSite)
            } catch (e: RefusSite) {
                if (e.code != 401 && e.code != 403) throw e
                refus = e
                continue
            }
            texte = lu
            a = essai
            if (lu.contains("<MPD")) break
        }
        if (texte.isEmpty() && refus != null) throw refus
        if (!texte.contains("<MPD")) {
            if (texte.trimStart().startsWith("<")) throw PageRecue(texte, t.url)
            throw RefusSite("Le manifeste DASH n'est pas lisible.")
        }
        val m = runCatching { Dash.lire(texte, t.url) }.getOrElse { throw RefusSite("Manifeste DASH illisible.") }
        if (m.protege) throw RefusSite("Cette vidéo est protégée (DRM) : son téléchargement est impossible.")
        if (m.direct) throw RefusSite("Diffusion en direct : seul un épisode ou un film complet peut être téléchargé.")
        val video = Dash.choisirVideo(m, t.piste) ?: throw RefusSite("Aucune piste d'image dans ce manifeste.")
        val audio = Dash.choisirAudio(m, t.audio)
        val image = piste(t, a, video, dossier, "image", "Image", 0f, if (audio != null) 0.8f else 1f, avance)
        if (audio == null) {
            val nom = "video." + image.extension
            if (!image.renameTo(File(dossier, nom))) throw IOException("enregistrement impossible")
            return nom
        }
        val son = piste(t, a, audio, dossier, "son", "Son", 0.8f, 0.15f, avance)
        return MoteurHls.reunir(image, son, dossier, avance)
    }

    private suspend fun piste(
        t: Tache, a: Acces, r: RepresentationDash, dossier: File, nom: String, libelle: String, debut: Float, part: Float, avance: Avancement
    ): File {
        val ext = if (r.mime.contains("webm")) "webm" else "mp4"
        val unique = r.fichierUnique
        if (unique != null) {
            // Piste en un seul fichier : découpée en blocs de 4 Mo, récupérés en parallèle comme des morceaux.
            val total = tailleDe(unique, a, t)
            val blocs = ArrayList<MoteurHls.Segment>()
            var debutBloc = 0L
            var n = 0L
            while (debutBloc < total) {
                val fin = minOf(total, debutBloc + BLOC) - 1
                blocs.add(MoteurHls.Segment(unique, null, n++, "bytes=$debutBloc-$fin"))
                debutBloc = fin + 1
            }
            return MoteurHls.telechargerSegments(t, a, blocs, null, dossier, nom, ts = false, libelle = libelle, debut = debut, part = part, avance = avance, extension = ext)
        }
        val segments = r.morceaux.mapIndexed { i, u -> MoteurHls.Segment(u, null, i.toLong(), r.plages.getOrNull(i)) }
        return MoteurHls.telechargerSegments(t, a, segments, r.init, dossier, nom, ts = false, libelle = libelle, debut = debut, part = part, avance = avance, extension = ext)
    }

    /** Taille d'un fichier distant, lue dans la réponse à une demande du premier octet. */
    private fun tailleDe(url: String, a: Acces, t: Tache): Long {
        val c = Reseau.ouvrir(url, a.referer, a.origine, t.agent, "bytes=0-0", prive = t.prive, cookiesDuSite = a.cookiesDuSite)
        try {
            if (c.responseCode !in 200..299) throw RefusSite("Le site a refusé l'accès (code ${c.responseCode}).", c.responseCode)
            val plage = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
            val total = plage ?: c.contentLengthLong
            if (total <= 0) throw RefusSite("Taille de la piste inconnue : téléchargement impossible.")
            return total
        } finally {
            c.disconnect()
        }
    }
}

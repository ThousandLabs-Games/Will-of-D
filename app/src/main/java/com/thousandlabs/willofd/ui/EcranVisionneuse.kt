package com.thousandlabs.willofd.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.thousandlabs.willofd.depot.Depot
import com.thousandlabs.willofd.depot.ElementDepot
import com.thousandlabs.willofd.util.Formats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Visionneuse intégrée : un téléchargement terminé se regarde dans Will of D (planches ou vidéo) pour vérifier
 * sa qualité avant de l'envoyer à Rio Poneglyph. Rien ne sort de la zone privée de Will of D.
 */
@Composable
fun EcranVisionneuse(id: String, onRetour: () -> Unit) {
    val aVerifierListe by Depot.aVerifier.collectAsState()
    val prets by Depot.elements.collectAsState()
    val donnees = remember(id, aVerifierListe, prets) { Depot.pourVisionneuse(id) }
    if (donnees == null) {
        LaunchedEffect(Unit) { onRetour() }
        return
    }
    val (e, dossier) = donnees
    val aVerifier = aVerifierListe.any { it.id == id }
    var confirmer by remember { mutableStateOf(false) }

    EcranSecondaire(e.titre, onRetour, actions = {
        if (aVerifier) {
            IconButton(onClick = { if (Depot.envoyer(id)) onRetour() }) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Envoyer à Rio Poneglyph", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { confirmer = true }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Supprimer") }
        }
    }) { marges ->
        Box(Modifier.fillMaxSize().padding(marges)) {
            if (e.estPages) Planches(e, dossier, aVerifier) else VideoLocale(e, dossier, aVerifier)
        }
    }

    if (confirmer) {
        AlertDialog(
            onDismissRequest = { confirmer = false },
            title = { Text("Supprimer ce téléchargement ?") },
            text = { Text("« ${e.titre} » sera effacé de Will of D sans être envoyé à Rio Poneglyph.") },
            confirmButton = {
                Button(onClick = { confirmer = false; Depot.supprimerAVerifier(id); onRetour() }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { confirmer = false }) { Text("Annuler") } }
        )
    }
}

@Composable
private fun Bandeau(texte: String) {
    Text(
        texte,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

// ------------------------------------------------------------------ Planches

private class PlancheDecodee(val image: Bitmap?, val largeur: Int, val hauteur: Int)

/** Décode une planche à la largeur de l'écran (jamais au-delà de l'original), sans saturer la mémoire. */
private fun decoder(f: File, largeurEcran: Int): PlancheDecodee {
    val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, bornes)
    val w = bornes.outWidth
    val h = bornes.outHeight
    if (w <= 0 || h <= 0) return PlancheDecodee(null, 0, 0)
    var echantillon = 1
    while (w / (echantillon * 2) >= largeurEcran || (w.toLong() / echantillon) * (h.toLong() / echantillon) > 12_000_000L) echantillon *= 2
    val image = runCatching {
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = echantillon })
    }.getOrNull()
    return PlancheDecodee(image, w, h)
}

@Composable
private fun Planches(e: ElementDepot, dossier: File, aVerifier: Boolean) {
    val largeurEcran = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Bandeau(
                listOfNotNull(
                    "${e.fichiers.size} page(s)",
                    Formats.taille(e.taille),
                    if (aVerifier) "à vérifier avant l'envoi" else "prêt pour Rio Poneglyph"
                ).joinToString(" · ")
            )
        }
        itemsIndexed(e.fichiers, key = { _, f -> f.nom }) { i, f ->
            val planche by produceState<PlancheDecodee?>(null, f.nom) {
                value = withContext(Dispatchers.IO) { decoder(File(dossier, f.nom), largeurEcran) }
            }
            val p = planche
            Column {
                when {
                    p == null -> Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    p.image == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        Text("Page ${i + 1} illisible sur ce téléphone", color = MaterialTheme.colorScheme.error)
                    }
                    else -> Image(
                        bitmap = p.image.asImageBitmap(),
                        contentDescription = "Page ${i + 1}",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().aspectRatio(p.largeur.toFloat() / p.hauteur)
                    )
                }
                // Dimensions réelles du fichier : de quoi juger la qualité avant l'envoi.
                Text(
                    "Page ${i + 1}" + (p?.takeIf { it.largeur > 0 }?.let { " · ${it.largeur} × ${it.hauteur} px" } ?: "") +
                        " · ${Formats.taille(f.taille)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }
}

// ------------------------------------------------------------------ Vidéo

private class InfosVideo(val largeur: Int, val hauteur: Int, val duree: Long)

@Composable
private fun VideoLocale(e: ElementDepot, dossier: File, aVerifier: Boolean) {
    val fichier = e.fichiers.firstOrNull()?.let { File(dossier, it.nom) }
    if (fichier == null || !fichier.isFile) {
        Bandeau("Fichier vidéo introuvable.")
        return
    }
    val infos by produceState<InfosVideo?>(null, fichier.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(fichier.path)
                    var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rotation == 90 || rotation == 270) { val t = w; w = h; h = t }
                    InfosVideo(w, h, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
                } finally {
                    r.release()
                }
            }.getOrNull()
        }
    }
    Column(Modifier.fillMaxSize()) {
        val rapport = infos?.takeIf { it.largeur > 0 && it.hauteur > 0 }?.let { it.largeur.toFloat() / it.hauteur } ?: (16f / 9f)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(rapport.coerceIn(0.4f, 3f))
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controle = MediaController(ctx)
                        controle.setAnchorView(this)
                        setMediaController(controle)
                        setVideoPath(fichier.path)
                        setOnPreparedListener { start() }
                        setOnErrorListener { _, _, _ -> true }
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.fillMaxSize()
            )
        }
        Bandeau(
            listOfNotNull(
                infos?.takeIf { it.hauteur > 0 }?.let { "${it.largeur} × ${it.hauteur} (${minOf(it.largeur, it.hauteur)}p)" },
                infos?.takeIf { it.duree > 0 }?.let { duree(it.duree) },
                Formats.taille(e.taille),
                if (aVerifier) "à vérifier avant l'envoi" else "prête pour Rio Poneglyph"
            ).joinToString(" · ")
        )
        Bandeau("Touchez la vidéo pour afficher les commandes de lecture. Si elle ne se lit pas ici (format rare), elle restera lisible dans Rio Poneglyph.")
    }
}

private fun duree(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d h %02d min".format(s / 3600, (s % 3600) / 60) else "%d min %02d s".format(s / 60, s % 60)
}

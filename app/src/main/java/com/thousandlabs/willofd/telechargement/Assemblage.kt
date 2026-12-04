package com.thousandlabs.willofd.telechargement

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Réunit une piste d'image et une piste de son téléchargées séparément (flux HLS ou DASH « démultiplexés »)
 * en un seul fichier MP4, avec les outils intégrés à Android : aucun réencodage, la qualité est intacte.
 */
object Assemblage {

    private fun piste(e: MediaExtractor, prefixe: String): Int =
        (0 until e.trackCount).firstOrNull { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefixe) == true } ?: -1

    /** Crée [sortie] à partir de l'image de [video] et du son de [audio]. Lève RefusSite si un format n'est pas pris en charge. */
    fun fusionner(video: File, audio: File, sortie: File, avance: (Float) -> Unit = {}) {
        val ev = MediaExtractor()
        val ea = MediaExtractor()
        var muxer: MediaMuxer? = null
        var demarre = false
        try {
            ev.setDataSource(video.path)
            ea.setDataSource(audio.path)
            val iv = piste(ev, "video/")
            val ia = piste(ea, "audio/")
            if (iv < 0) throw RefusSite("Piste d'image illisible : assemblage impossible.")
            if (ia < 0) throw RefusSite("Piste de son illisible : assemblage impossible.")
            ev.selectTrack(iv)
            ea.selectTrack(ia)
            val fv = ev.getTrackFormat(iv)
            val fa = ea.getTrackFormat(ia)
            val m = MediaMuxer(sortie.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val tv = try { m.addTrack(fv) } catch (e: Exception) {
                throw RefusSite("Format d'image non pris en charge pour l'assemblage (${fv.getString(MediaFormat.KEY_MIME)}).")
            }
            val ta = try { m.addTrack(fa) } catch (e: Exception) {
                throw RefusSite("Format de son non pris en charge pour l'assemblage (${fa.getString(MediaFormat.KEY_MIME)}).")
            }
            m.start()
            demarre = true

            val taille = maxOf(
                if (fv.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) fv.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0,
                if (fa.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) fa.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0,
                8 * 1024 * 1024
            )
            val tampon = ByteBuffer.allocateDirect(taille)
            val info = MediaCodec.BufferInfo()
            // Les flux TS commencent rarement à zéro : même origine pour les deux pistes, pour garder la synchro.
            val base = listOf(ev.sampleTime, ea.sampleTime).filter { it >= 0 }.minOrNull() ?: 0L
            val duree = (if (fv.containsKey(MediaFormat.KEY_DURATION)) fv.getLong(MediaFormat.KEY_DURATION) else 0L).coerceAtLeast(1L)
            var finV = false
            var finA = false
            var dernierV = -1L
            var dernierA = -1L
            var n = 0
            while (!finV || !finA) {
                // Écriture entrelacée : toujours l'échantillon le plus ancien des deux pistes.
                val prendreVideo = when {
                    finA -> true
                    finV -> false
                    else -> ev.sampleTime <= ea.sampleTime
                }
                val e = if (prendreVideo) ev else ea
                tampon.clear()
                val lu = e.readSampleData(tampon, 0)
                if (lu < 0) {
                    if (prendreVideo) finV = true else finA = true
                    continue
                }
                var temps = (e.sampleTime - base).coerceAtLeast(0L)
                // Horodatage strictement croissant par piste (exigé par le format MP4).
                if (prendreVideo) { if (temps <= dernierV) temps = dernierV + 1; dernierV = temps }
                else { if (temps <= dernierA) temps = dernierA + 1; dernierA = temps }
                info.set(0, lu, temps, if (e.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                m.writeSampleData(if (prendreVideo) tv else ta, tampon, info)
                e.advance()
                if (prendreVideo && ++n % 300 == 0) avance((temps.toFloat() / duree).coerceIn(0f, 1f))
            }
        } finally {
            runCatching { if (demarre) muxer?.stop() }
            runCatching { muxer?.release() }
            ev.release()
            ea.release()
        }
        if (sortie.length() < 32 * 1024) {
            sortie.delete()
            throw RefusSite("Assemblage de l'image et du son impossible.")
        }
    }
}

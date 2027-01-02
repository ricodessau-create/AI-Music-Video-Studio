package com.example.aivideostudio.rico

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Schneidet eigene Aufnahmen direkt auf dem Handy. */
@OptIn(UnstableApi::class)
class VideoCutter(private val context: Context) {

    suspend fun cut(files: List<Uri>, song: Uri?, action: RicoAction, brain: RicoBrain?, notes: List<String>, onStatus: (String) -> Unit): List<File> {
        require(files.isNotEmpty()) { "Füge zuerst Videos hinzu." }
        val music = action.mode == CutMode.MUSIC
        require(!music || song != null) { "Für ein Musikvideo brauche ich noch das Lied." }
        val shorts = action.mode == CutMode.SHORTS
        val listening = !music
        val watching = !shorts && !action.removePauses
        val sources = files.mapIndexed { i, uri ->
            Levels.footage(context, uri, sound = listening, pictures = watching) { part ->
                onStatus("Ich sehe mir Aufnahme ${i + 1} von ${files.size} an: ${(part * 100).toInt()} %")
            }
        }
        val format = action.format ?: if (shorts) "9:16" else "16:9"
        val plans: List<List<Clip>> = when (action.mode) {
            CutMode.MUSIC -> {
                onStatus("Ich höre mir das Lied an")
                val track = Levels.sound(context, song!!) ?: error("Im Lied wurde kein Ton gefunden.")
                val length = min(track.values.size * track.step, action.length?.toDouble() ?: Double.MAX_VALUE)
                val rated = rate(CutPlan.segments(sources), files, sources, action.wish, brain, notes, onStatus)
                // Unpassendes weglassen, solange genug Material bleibt.
                val good = rated.filter { it.score >= 0.25 }
                listOf(CutPlan.fillBeats(if (good.size >= 4) good else rated, CutPlan.beatGrid(CutPlan.beats(track), track, length), sources))
            }
            CutMode.SHORTS -> {
                val found = sources.flatMapIndexed { i, media ->
                    if (media.isImage) emptyList() else CutPlan.highlights(i, media, (action.length ?: 30).toDouble(), if (brain == null) action.count else action.count * 2)
                }.sortedByDescending { it.score }.take(action.count * 2)
                listenFirst(found, files, action, brain, onStatus).take(action.count).map { listOf(it) }
            }
            CutMode.FOOTAGE -> listOf(
                CutPlan.pickBest(
                    rate(if (action.removePauses) CutPlan.withoutPauses(sources) else CutPlan.segments(sources), files, sources, action.wish, brain, notes, onStatus)
                        // Ohne Wunschlänge bleibt alles drin, was halbwegs zum Wunsch passt.
                        .let { rated -> rated.filter { brain == null || action.length != null || it.score >= 0.4 }.ifEmpty { rated } },
                    action.length?.toDouble()
                )
            )
        }.filter { it.isNotEmpty() }
        require(plans.isNotEmpty()) { "In den Aufnahmen habe ich kein brauchbares Material gefunden." }
        // Das Sprachmodell macht Platz für den Videoschnitt.
        brain?.sleep()
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.GERMANY).format(Date())
        val title = when (action.mode) { CutMode.MUSIC -> "Musikvideo"; CutMode.SHORTS -> "Short"; CutMode.FOOTAGE -> "Schnitt" }
        val folder = File(context.getExternalFilesDir(null), "rendered_videos").apply { mkdirs() }
        return plans.mapIndexed { i, clips ->
            val target = File(folder, "$PREFIX${title}${if (plans.size > 1) " ${i + 1}" else ""}_$stamp.mp4")
            val part = File(folder, target.name + ".teil")
            try {
                render(clips, files, sources, if (music) song else null, format, part) { percent ->
                    onStatus("${if (plans.size > 1) "Video ${i + 1} von ${plans.size}" else "Ich schneide"}: $percent %")
                }
                if (!part.renameTo(target)) throw IOException("Das Video konnte nicht gespeichert werden.")
            } finally {
                part.delete()
            }
            target
        }
    }

    /** Rico sieht sich die aussichtsreichsten Stücke an und gibt Noten. */
    private suspend fun rate(clips: List<Clip>, files: List<Uri>, sources: List<Footage>, wish: String, brain: RicoBrain?, notes: List<String>, onStatus: (String) -> Unit): List<Clip> {
        if (brain == null || wish.isBlank()) return clips
        val candidates = clips.indices.sortedByDescending { clips[it].score }.take(LOOKS)
        val scores = HashMap<Int, Double>()
        candidates.forEachIndexed { i, index ->
            onStatus("Ich sehe mir Szene ${i + 1} von ${candidates.size} genauer an")
            val clip = clips[index]
            val sheet = Levels.sheet(context, files[clip.source], sources[clip.source].isImage, clip.start, clip.duration) ?: return@forEachIndexed
            Judge.parseRating(brain.look(sheet, Judge.rating(wish, notes)))?.let { scores[index] = it }
        }
        return clips.mapIndexed { i, clip -> clip.copy(score = scores[i] ?: clip.score * 0.2) }
    }

    /** Rico hört in die Abschnitte hinein und ordnet sie. */
    private suspend fun listenFirst(clips: List<Clip>, files: List<Uri>, action: RicoAction, brain: RicoBrain?, onStatus: (String) -> Unit): List<Clip> {
        if (brain == null || clips.size < 2) return clips
        val texts = clips.mapIndexed { i, clip ->
            onStatus("Ich höre mir Abschnitt ${i + 1} von ${clips.size} an")
            Levels.wav(context, files[clip.source], clip.start, min(clip.duration, 28.0))?.let { brain.listen(it) }.orEmpty()
        }
        onStatus("Ich suche die besten Stellen aus")
        return Judge.parseOrder(brain.answer(Judge.order(action.wish, texts), 60), clips.size).map { clips[it] }
    }

    private suspend fun render(clips: List<Clip>, files: List<Uri>, sources: List<Footage>, song: Uri?, format: String, target: File, onPercent: (Int) -> Unit) {
        val (width, height) = when (format) { "9:16" -> 1080 to 1920; "1:1" -> 1080 to 1080; else -> 1920 to 1080 }
        // Quer bleibt alles sichtbar, hochkant und quadratisch wird gefüllt.
        val layout = if (format == "16:9") Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        val items = clips.map { clip ->
            val image = sources[clip.source].isImage
            val media = MediaItem.Builder().setUri(files[clip.source]).setMimeType(Levels.type(context, files[clip.source])).apply {
                if (image) setImageDurationMs((clip.duration * 1000).toLong())
                if (!image) setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs((clip.start * 1000).toLong())
                        .setEndPositionMs(((clip.start + clip.duration) * 1000).toLong()).build()
                )
            }.build()
            EditedMediaItem.Builder(media)
                .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(width, height, layout))))
                .apply {
                    if (image) { setDurationUs((clip.duration * 1_000_000).toLong()); setFrameRate(30) }
                    if (song != null) setRemoveAudio(true)
                }.build()
        }
        val sequences = arrayListOf(EditedMediaItemSequence(items))
        if (song != null) {
            val length = clips.sumOf { it.duration }
            val media = MediaItem.Builder().setUri(song).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setEndPositionMs((length * 1000).toLong()).build()
            ).build()
            sequences.add(EditedMediaItemSequence(listOf(EditedMediaItem.Builder(media).setRemoveVideo(true).build())))
        }
        val composition = Composition.Builder(sequences).apply {
            // Aufnahmen ohne Ton dürfen zwischen solchen mit Ton stehen.
            if (song == null) experimentalSetForceAudioTrack(true)
            if (Build.VERSION.SDK_INT >= 29) setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        }.build()
        withContext(Dispatchers.Main) {
            coroutineScope {
                lateinit var transformer: Transformer
                val progress = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    val holder = ProgressHolder()
                    while (true) {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onPercent(holder.progress)
                        delay(500)
                    }
                }
                try {
                    suspendCancellableCoroutine<Unit> { continuation ->
                        transformer = Transformer.Builder(context)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                    if (continuation.isActive) continuation.resume(Unit)
                                }

                                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                    if (continuation.isActive) continuation.resumeWithException(
                                        IOException("Der Schnitt ist fehlgeschlagen: ${exportException.errorCodeName}", exportException)
                                    )
                                }
                            }).build()
                        continuation.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { transformer.cancel() } }
                        transformer.start(composition, target.path)
                        progress.start()
                    }
                } finally {
                    progress.cancel()
                }
            }
        }
    }

    companion object {
        const val PREFIX = "rico_"
        /** Jeder Blick dauert auf dem Handy einige Sekunden. */
        private const val LOOKS = 20
    }
}

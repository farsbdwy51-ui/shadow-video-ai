package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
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
import com.example.model.AspectRatioOption
import com.example.model.MovieProject
import com.example.model.MovieScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ExportCodec(val mimeType: String, val label: String) {
    H264(MimeTypes.VIDEO_H264, "H.264 (AVC)"),
    H265(MimeTypes.VIDEO_H265, "H.265 (HEVC)")
}

enum class ExportResolution(val shortSidePx: Int, val label: String) {
    RES_720P(720, "720p HD"),
    RES_1080P(1080, "1080p Full HD"),
    RES_4K(2160, "4K UHD")
}

data class ExportConfig(
    val codec: ExportCodec = ExportCodec.H264,
    val resolution: ExportResolution = ExportResolution.RES_720P,
    val aspectRatio: AspectRatioOption = AspectRatioOption.LANDSCAPE_16_9,
    val includeBackgroundScore: Boolean = true
)

data class ExportOutcome(
    val outputFilePath: String,
    val galleryUri: String?,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val codecLabel: String,
    val resolutionLabel: String
)

class ExportEngine(private val context: Context) {

    companion object {
        private const val TAG = "ExportEngine"

        fun isCodecSupported(codec: ExportCodec): Boolean {
            return try {
                val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                list.codecInfos.any { info ->
                    info.isEncoder && info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) }
                }
            } catch (_: Exception) {
                codec == ExportCodec.H264
            }
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun exportMovie(
        project: MovieProject,
        scenes: List<MovieScene>,
        scoreTrackPath: String?,
        config: ExportConfig,
        onProgress: (Int) -> Unit
    ): Result<ExportOutcome> {
        val validScenes = scenes
            .sortedBy { it.orderIndex }
            .filter { !it.videoClipPath.isNullOrBlank() && File(it.videoClipPath).exists() }

        if (validScenes.isEmpty()) {
            return Result.failure(IllegalStateException("No valid rendered scene video clips available to merge."))
        }

        val effectiveCodec = if (config.codec == ExportCodec.H265 && !isCodecSupported(ExportCodec.H265)) {
            ExportCodec.H264
        } else {
            config.codec
        }

        val outDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "shadow_movie" }
        val outFile = File(outDir, "${safeTitle}_${System.currentTimeMillis()}.mp4")
        if (outFile.exists()) outFile.delete()

        return try {
            val exportResult = runTransformerExport(
                scenes = validScenes,
                scoreTrackPath = if (config.includeBackgroundScore) scoreTrackPath else null,
                outputPath = outFile.absolutePath,
                codec = effectiveCodec,
                resolution = config.resolution,
                aspectRatio = config.aspectRatio,
                onProgress = onProgress
            )

            val savedUri = publishToMediaStore(outFile, outFile.name)
            val measuredDurationMs = readDurationMs(outFile.absolutePath)
                .takeIf { it > 0 } ?: exportResult.durationMs

            Result.success(
                ExportOutcome(
                    outputFilePath = outFile.absolutePath,
                    galleryUri = savedUri?.toString(),
                    fileSizeBytes = outFile.length(),
                    durationMs = measuredDurationMs,
                    codecLabel = effectiveCodec.label,
                    resolutionLabel = config.resolution.label
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "MP4 export failed", e)
            Result.failure(e)
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformerExport(
        scenes: List<MovieScene>,
        scoreTrackPath: String?,
        outputPath: String,
        codec: ExportCodec,
        resolution: ExportResolution,
        aspectRatio: AspectRatioOption,
        onProgress: (Int) -> Unit
    ): ExportResult = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val (w, h) = computeTargetDimensions(resolution, aspectRatio)
            val presentation = Presentation.createForWidthAndHeight(
                w,
                h,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )

            val videoEditedItems = scenes.map { scene ->
                val clipBuilder = MediaItem.Builder().setUri(Uri.fromFile(File(scene.videoClipPath!!)))
                if (scene.trimStartMs > 0L || scene.trimEndMs in 1000L until (scene.durationSec * 1000L)) {
                    clipBuilder.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(scene.trimStartMs)
                            .setEndPositionMs(scene.trimEndMs.coerceAtLeast(scene.trimStartMs + 1000L))
                            .build()
                    )
                }
                EditedMediaItem.Builder(clipBuilder.build())
                    .setEffects(Effects(emptyList(), listOf(presentation)))
                    .build()
            }

            val videoSequence = EditedMediaItemSequence.withAudioAndVideoFrom(videoEditedItems)
            val sequences = mutableListOf(videoSequence)

            // Mix background cinema score if present
            if (!scoreTrackPath.isNullOrBlank() && File(scoreTrackPath).exists()) {
                val scoreItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(scoreTrackPath)))).build()
                val scoreSequence = EditedMediaItemSequence.withAudioFrom(listOf(scoreItem))
                    .buildUpon()
                    .setIsLooping(true)
                    .build()
                sequences.add(scoreSequence)
            }

            // Mix per-scene voiceover audio tracks if generated
            val voiceItems = scenes.mapNotNull { scene ->
                val audioPath = scene.audioClipPath
                if (!audioPath.isNullOrBlank() && File(audioPath).exists()) {
                    EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(audioPath)))).build()
                } else null
            }
            if (voiceItems.isNotEmpty() && voiceItems.size == scenes.size) {
                sequences.add(EditedMediaItemSequence.withAudioFrom(voiceItems))
            }

            val composition = Composition.Builder(sequences).build()
            val handler = Handler(Looper.getMainLooper())
            var transformer: Transformer? = null
            var polling = true

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    polling = false
                    onProgress(100)
                    if (cont.isActive) cont.resume(exportResult)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    polling = false
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }

            transformer = Transformer.Builder(context)
                .setVideoMimeType(codec.mimeType)
                .addListener(listener)
                .build()

            val holder = ProgressHolder()
            val pollRunnable = object : Runnable {
                override fun run() {
                    if (!polling) return
                    val state = transformer.getProgress(holder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress.coerceIn(0, 99))
                    }
                    if (state != Transformer.PROGRESS_STATE_NOT_STARTED && polling) {
                        handler.postDelayed(this, 350L)
                    }
                }
            }

            cont.invokeOnCancellation {
                polling = false
                handler.post {
                    try {
                        transformer.cancel()
                    } catch (_: Exception) {
                    }
                }
            }

            transformer.start(composition, outputPath)
            handler.postDelayed(pollRunnable, 350L)
        }
    }

    private fun computeTargetDimensions(resolution: ExportResolution, aspect: AspectRatioOption): Pair<Int, Int> {
        val base = resolution.shortSidePx
        return when (aspect) {
            AspectRatioOption.LANDSCAPE_16_9 -> when (resolution) {
                ExportResolution.RES_720P -> 1280 to 720
                ExportResolution.RES_1080P -> 1920 to 1080
                ExportResolution.RES_4K -> 3840 to 2160
            }
            AspectRatioOption.PORTRAIT_9_16 -> when (resolution) {
                ExportResolution.RES_720P -> 720 to 1280
                ExportResolution.RES_1080P -> 1080 to 1920
                ExportResolution.RES_4K -> 2160 to 3840
            }
            AspectRatioOption.SQUARE_1_1 -> base to base
        }
    }

    private suspend fun publishToMediaStore(sourceFile: File, displayName: String): Uri? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ShadowVideoAI")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return@withContext null
                val dest = File(moviesDir, displayName)
                sourceFile.copyTo(dest, overwrite = true)
                Uri.fromFile(dest)
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore publish failed; keeping internal export file", e)
            null
        }
    }

    private fun readDurationMs(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }
}

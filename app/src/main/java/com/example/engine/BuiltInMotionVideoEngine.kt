package com.example.engine

import android.content.Context
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.example.ai.CharacterConsistencyEngine
import com.example.model.AspectRatioOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BuiltInMotionVideoEngine(
    private val context: Context,
    private val characterEngine: CharacterConsistencyEngine
) : CinematicVideoEngine {

    companion object {
        private const val TAG = "BuiltInMotionEngine"
    }

    override val info: EngineInfo
        get() = EngineInfo(
            id = "gemini_motion",
            displayName = "Gemini Nano Banana 2.1 + Media3 Motion",
            provider = "Firebase AI Logic + On-Device Media3",
            isFreeTier = true,
            isLocalOrOpenSource = false,
            requiresApiKey = false,
            quotaDescription = "Included via App Check (Blaze/Spark AI quota applies; zero API key needed)",
            capabilities = setOf(
                EngineCapability.TEXT_TO_IMAGE,
                EngineCapability.IMAGE_REFERENCE,
                EngineCapability.IMAGE_TO_VIDEO,
                EngineCapability.AI_UPSCALING,
                EngineCapability.FRAME_INTERPOLATION
            ),
            status = if (hasNetwork()) EngineStatus.ONLINE else EngineStatus.OFFLINE,
            statusDetail = if (hasNetwork()) "Ready" else "Network unavailable"
        )

    private fun hasNetwork(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun checkHealth(): EngineInfo = info

    @OptIn(UnstableApi::class)
    override suspend fun generateSceneVideo(request: VideoGenerationRequest): Result<VideoGenerationResult> {
        return try {
            if (!hasNetwork()) {
                return Result.failure(IllegalStateException("Network offline: cannot reach Gemini Nano Banana 2.1."))
            }

            // 1. Generate consistent keyframe image (uses character reference portraits when present)
            val keyframeResult = if (!request.scene.keyframePath.isNullOrBlank() && File(request.scene.keyframePath).exists()) {
                Result.success(request.scene.keyframePath)
            } else {
                characterEngine.generateConsistentSceneKeyframe(
                    projectId = request.projectId,
                    scene = request.scene,
                    characters = request.characters,
                    worldBuilding = request.worldBuilding,
                    aspectRatio = request.aspectRatio
                )
            }

            val keyframePath = keyframeResult.getOrElse { return Result.failure(it) }
            val durationMs = (request.scene.durationSec.coerceIn(2L, 60L)) * 1000L

            val outDir = File(context.filesDir, "studio_media/${request.projectId}").apply { mkdirs() }
            val outFile = File(outDir, "scene_${request.scene.id.ifBlank { request.scene.orderIndex.toString() }}_clip.mp4")
            if (outFile.exists()) outFile.delete()

            // 2. Render smooth camera motion MP4 using Media3 Transformer
            renderImageMotionClip(
                imagePath = keyframePath,
                outputPath = outFile.absolutePath,
                durationMs = durationMs,
                cameraMovement = request.scene.cameraMovement,
                aspectRatio = request.aspectRatio
            )

            val actualMs = readMediaDurationMs(outFile.absolutePath).coerceAtLeast(durationMs)
            Result.success(
                VideoGenerationResult(
                    keyframePath = keyframePath,
                    videoClipPath = outFile.absolutePath,
                    durationMs = actualMs
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Scene video generation failed", e)
            Result.failure(e)
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun renderImageMotionClip(
        imagePath: String,
        outputPath: String,
        durationMs: Long,
        cameraMovement: String,
        aspectRatio: AspectRatioOption
    ) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(File(imagePath)))
                .setImageDurationMs(durationMs)
                .build()

            val totalUs = durationMs * 1000f
            val motionLower = cameraMovement.lowercase()
            val motionEffect = MatrixTransformation { presentationTimeUs ->
                val t = (presentationTimeUs / totalUs).coerceIn(0f, 1f)
                val matrix = Matrix()
                when {
                    "pan left" in motionLower -> {
                        matrix.postScale(1.14f, 1.14f)
                        matrix.postTranslate(0.06f - 0.12f * t, 0f)
                    }
                    "pan right" in motionLower -> {
                        matrix.postScale(1.14f, 1.14f)
                        matrix.postTranslate(-0.06f + 0.12f * t, 0f)
                    }
                    "crane" in motionLower || "aerial" in motionLower -> {
                        val s = 1.18f - 0.14f * t
                        matrix.postScale(s, s)
                        matrix.postTranslate(0f, -0.05f + 0.10f * t)
                    }
                    "tracking" in motionLower -> {
                        val s = 1.08f + 0.08f * t
                        matrix.postScale(s, s)
                        matrix.postTranslate(-0.04f + 0.08f * t, 0f)
                    }
                    "static" in motionLower -> {
                        val s = 1.01f + 0.02f * t
                        matrix.postScale(s, s)
                    }
                    else -> {
                        // Slow Dolly In
                        val s = 1.0f + 0.15f * t
                        matrix.postScale(s, s)
                    }
                }
                matrix
            }

            val (w, h) = when (aspectRatio) {
                AspectRatioOption.LANDSCAPE_16_9 -> 1280 to 720
                AspectRatioOption.PORTRAIT_9_16 -> 720 to 1280
                AspectRatioOption.SQUARE_1_1 -> 720 to 720
            }

            val presentation = Presentation.createForWidthAndHeight(
                w,
                h,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )

            val editedItem = EditedMediaItem.Builder(mediaItem)
                .setFrameRate(30)
                .setEffects(
                    androidx.media3.transformer.Effects(
                        emptyList(),
                        listOf(motionEffect, presentation)
                    )
                )
                .build()

            var transformer: Transformer? = null
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }

            transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(listener)
                .build()

            cont.invokeOnCancellation {
                Handler(Looper.getMainLooper()).post {
                    try {
                        transformer.cancel()
                    } catch (_: Exception) {
                    }
                }
            }

            transformer.start(editedItem, outputPath)
        }
    }

    private fun readMediaDurationMs(path: String): Long {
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

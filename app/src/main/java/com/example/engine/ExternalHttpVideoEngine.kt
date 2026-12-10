package com.example.engine

import android.util.Log
import com.example.data.CustomEngineConfig
import com.example.data.SecureVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ExternalHttpVideoEngine(
    private val config: CustomEngineConfig,
    private val vault: SecureVault,
    private val isFreeTier: Boolean,
    private val quotaDesc: String
) : CinematicVideoEngine {

    companion object {
        private const val TAG = "ExternalVideoEngine"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private var cachedStatus = EngineStatus.OFFLINE
    private var cachedDetail = "Not checked yet"

    override val info: EngineInfo
        get() = EngineInfo(
            id = config.id,
            displayName = config.name,
            provider = config.engineType,
            isFreeTier = isFreeTier,
            isLocalOrOpenSource = true,
            requiresApiKey = config.engineType == "HUGGINGFACE",
            quotaDescription = quotaDesc,
            capabilities = setOf(
                EngineCapability.TEXT_TO_VIDEO,
                EngineCapability.IMAGE_TO_VIDEO,
                EngineCapability.TEXT_TO_IMAGE
            ),
            status = cachedStatus,
            statusDetail = cachedDetail
        )

    override suspend fun checkHealth(): EngineInfo = withContext(Dispatchers.IO) {
        val token = vault.getEngineApiKey(config.id)
        if (config.engineType == "HUGGINGFACE" && token.isBlank()) {
            cachedStatus = EngineStatus.AUTH_REQUIRED
            cachedDetail = "API token required in Engine Settings"
            return@withContext info
        }

        try {
            val reqBuilder = Request.Builder().url(config.endpointUrl).get()
            if (token.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $token")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    in 200..299, 405 -> {
                        cachedStatus = EngineStatus.ONLINE
                        cachedDetail = "Reachable (HTTP ${resp.code})"
                    }
                    401, 403 -> {
                        cachedStatus = EngineStatus.AUTH_REQUIRED
                        cachedDetail = "Unauthorized (HTTP ${resp.code})"
                    }
                    429 -> {
                        cachedStatus = EngineStatus.QUOTA_EXCEEDED
                        cachedDetail = "Rate limit exceeded (HTTP 429)"
                    }
                    else -> {
                        cachedStatus = EngineStatus.OFFLINE
                        cachedDetail = "Endpoint returned HTTP ${resp.code}"
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cachedStatus = EngineStatus.OFFLINE
            cachedDetail = "Offline: ${e.localizedMessage ?: "Unreachable"}"
        }
        info
    }

    override suspend fun generateSceneVideo(request: VideoGenerationRequest): Result<VideoGenerationResult> =
        withContext(Dispatchers.IO) {
            try {
                val token = vault.getEngineApiKey(config.id)
                if (config.engineType == "HUGGINGFACE" && token.isBlank()) {
                    cachedStatus = EngineStatus.AUTH_REQUIRED
                    return@withContext Result.failure(
                        IllegalStateException("Engine '${config.name}' requires a valid API token. Configure it in Engine Settings.")
                    )
                }

                val payload = JSONObject().apply {
                    put("inputs", request.scene.cinematicPrompt)
                    put("model", config.modelId)
                    put("duration_sec", request.scene.durationSec)
                    put("aspect_ratio", request.aspectRatio.wire)
                }.toString()

                val reqBuilder = Request.Builder()
                    .url(config.endpointUrl)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                if (token.isNotBlank()) {
                    reqBuilder.addHeader("Authorization", "Bearer $token")
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val msg = "External engine '${config.name}' returned HTTP ${resp.code}"
                        cachedStatus = when (resp.code) {
                            401, 403 -> EngineStatus.AUTH_REQUIRED
                            429 -> EngineStatus.QUOTA_EXCEEDED
                            else -> EngineStatus.OFFLINE
                        }
                        cachedDetail = msg
                        return@withContext Result.failure(IllegalStateException(msg))
                    }

                    val bytes = resp.body?.bytes()
                    if (bytes == null || bytes.isEmpty()) {
                        return@withContext Result.failure(IllegalStateException("External engine returned empty video payload."))
                    }

                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (!contentType.contains("video") && !contentType.contains("octet-stream")) {
                        return@withContext Result.failure(
                            IllegalStateException("Engine returned non-video response ($contentType). Verify workflow endpoint.")
                        )
                    }

                    val safeDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp", "shadow_ext_${request.projectId}").apply { mkdirs() }
                    val outFile = File(safeDir, "ext_${request.scene.id}.mp4")
                    FileOutputStream(outFile).use { it.write(bytes) }

                    cachedStatus = EngineStatus.ONLINE
                    cachedDetail = "Generated ${bytes.size / 1024} KB"
                    Result.success(
                        VideoGenerationResult(
                            keyframePath = request.scene.keyframePath.orEmpty(),
                            videoClipPath = outFile.absolutePath,
                            durationMs = request.scene.durationSec * 1000L
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "External engine generation failed", e)
                cachedStatus = EngineStatus.OFFLINE
                cachedDetail = e.localizedMessage ?: "Connection failed"
                Result.failure(e)
            }
        }
}

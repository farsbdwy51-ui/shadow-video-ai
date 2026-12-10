package com.example.engine

import com.example.data.CustomEngineConfig
import com.example.data.SecureVault
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.MovieScene
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EngineStatus {
    ONLINE,
    OFFLINE,
    AUTH_REQUIRED,
    QUOTA_EXCEEDED
}

enum class EngineCapability {
    TEXT_TO_IMAGE,
    IMAGE_REFERENCE,
    TEXT_TO_VIDEO,
    IMAGE_TO_VIDEO,
    AI_UPSCALING,
    FRAME_INTERPOLATION
}

data class EngineInfo(
    val id: String,
    val displayName: String,
    val provider: String,
    val isFreeTier: Boolean,
    val isLocalOrOpenSource: Boolean,
    val requiresApiKey: Boolean,
    val quotaDescription: String,
    val capabilities: Set<EngineCapability>,
    val status: EngineStatus,
    val statusDetail: String = ""
)

data class VideoGenerationRequest(
    val projectId: String,
    val scene: MovieScene,
    val characters: List<CharacterProfile>,
    val worldBuilding: String,
    val aspectRatio: AspectRatioOption
)

data class VideoGenerationResult(
    val keyframePath: String,
    val videoClipPath: String,
    val durationMs: Long
)

interface CinematicVideoEngine {
    val info: EngineInfo
    suspend fun checkHealth(): EngineInfo
    suspend fun generateSceneVideo(request: VideoGenerationRequest): Result<VideoGenerationResult>
}

class VideoEngineRegistry(
    private val builtInEngine: BuiltInMotionVideoEngine,
    private val vault: SecureVault
) {
    private val _engines = MutableStateFlow<List<CinematicVideoEngine>>(emptyList())
    val engines: StateFlow<List<CinematicVideoEngine>> = _engines.asStateFlow()

    private val customEngines = mutableListOf<CinematicVideoEngine>()

    init {
        rebuildList()
    }

    private fun defaultExternalAdapters(): List<CinematicVideoEngine> = listOf(
        ExternalHttpVideoEngine(
            config = CustomEngineConfig(
                id = "hf_wan_2_1",
                name = "HuggingFace Wan2.1 Open-Source (BYOK)",
                endpointUrl = "https://api-inference.huggingface.co/models/Wan-AI/Wan2.1-T2V-14B",
                engineType = "HUGGINGFACE",
                modelId = "Wan-AI/Wan2.1-T2V-14B"
            ),
            vault = vault,
            isFreeTier = true,
            quotaDesc = "Free HF tier rate-limited; requires user HF token"
        ),
        ExternalHttpVideoEngine(
            config = CustomEngineConfig(
                id = "local_comfyui",
                name = "Local / Self-Hosted ComfyUI Engine",
                endpointUrl = "http://127.0.0.1:8188/prompt",
                engineType = "CUSTOM_REST",
                modelId = "comfyui-video-workflow"
            ),
            vault = vault,
            isFreeTier = true,
            quotaDesc = "Zero cloud cost; requires local ComfyUI/GPU server"
        )
    )

    fun syncCustomConfigs(configs: List<CustomEngineConfig>) {
        customEngines.clear()
        configs.forEach { cfg ->
            customEngines.add(
                ExternalHttpVideoEngine(
                    config = cfg,
                    vault = vault,
                    isFreeTier = true,
                    quotaDesc = "User-registered endpoint (${cfg.endpointUrl})"
                )
            )
        }
        rebuildList()
    }

    private fun rebuildList() {
        _engines.value = listOf(builtInEngine) + defaultExternalAdapters() + customEngines
    }

    fun resolveEngine(engineId: String): CinematicVideoEngine =
        _engines.value.firstOrNull { it.info.id == engineId } ?: builtInEngine

    suspend fun refreshAllStatuses(): List<EngineInfo> {
        return _engines.value.map { engine ->
            engine.checkHealth()
        }
    }
}

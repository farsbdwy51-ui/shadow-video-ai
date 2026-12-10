package com.example.engine

import android.util.Log
import com.example.data.StudioRepository
import com.example.model.CharacterProfile
import com.example.model.JobStatus
import com.example.model.JobTaskType
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.ProductionJob
import com.example.model.ProjectStatus
import com.example.model.SceneStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class ProductionQueueState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val activeSceneIndex: Int = -1,
    val completedCount: Int = 0,
    val totalCount: Int = 0,
    val statusMessage: String = "",
    val lastError: String? = null
)

class ProductionManager(
    private val repository: StudioRepository,
    private val engineRegistry: VideoEngineRegistry,
    private val voiceStudio: AiVoiceStudio
) {
    companion object {
        private const val TAG = "ProductionManager"
        private const val MAX_RETRIES = 4

        fun computeVerifiedActualDurationSec(scenes: List<MovieScene>): Long {
            return scenes
                .filter { scene ->
                    scene.statusEnum == SceneStatus.COMPLETED &&
                        !scene.videoClipPath.isNullOrBlank() &&
                        File(scene.videoClipPath).let { it.exists() && it.length() > 1024L }
                }
                .sumOf { (it.effectiveDurationMs / 1000L).coerceAtLeast(1L) }
        }
    }

    private val _queueState = MutableStateFlow(ProductionQueueState())
    val queueState: StateFlow<ProductionQueueState> = _queueState.asStateFlow()

    private var activeJob: Job? = null

    fun startOrResumeProduction(
        scope: CoroutineScope,
        project: MovieProject,
        characters: List<CharacterProfile>,
        scenes: List<MovieScene>,
        dialect: VoiceDialect,
        activeEngineId: String
    ) {
        if (_queueState.value.isRunning) return
        _queueState.value = ProductionQueueState(
            isRunning = true,
            isPaused = false,
            completedCount = scenes.count { it.statusEnum == SceneStatus.COMPLETED },
            totalCount = scenes.size,
            statusMessage = "Initializing production pipeline..."
        )

        activeJob = scope.launch {
            try {
                repository.updateProjectFields(
                    project.id,
                    mapOf("status" to ProjectStatus.GENERATING.name)
                )

                // Ensure cinema score bed exists
                voiceStudio.generateCinemaScoreTrack(project.id, project.musicMood, 14)

                val ordered = scenes.sortedBy { it.orderIndex }
                var verifiedCompletedCount = 0
                var verifiedDurationSec = 0L

                for (scene in ordered) {
                    if (_queueState.value.isPaused) {
                        _queueState.value = _queueState.value.copy(
                            isRunning = false,
                            statusMessage = "Production paused. Ready to resume."
                        )
                        return@launch
                    }

                    val hasValidClip = scene.statusEnum == SceneStatus.COMPLETED &&
                        !scene.videoClipPath.isNullOrBlank() &&
                        File(scene.videoClipPath).let { it.exists() && it.length() > 1024L }

                    if (hasValidClip) {
                        verifiedCompletedCount++
                        verifiedDurationSec += (scene.effectiveDurationMs / 1000L).coerceAtLeast(1L)
                        continue
                    }

                    val res = renderSingleSceneWithRetry(
                        project = project,
                        scene = scene,
                        characters = characters,
                        dialect = dialect,
                        engineId = activeEngineId
                    )
                    if (res.isSuccess) {
                        verifiedCompletedCount++
                        verifiedDurationSec += (scene.effectiveDurationMs / 1000L).coerceAtLeast(1L)
                    }
                }

                // Never claim project READY unless all scenes succeeded AND verified duration meets >= 95% of target
                val meetsDuration = verifiedDurationSec >= (project.targetDurationSec * 0.95).toLong()
                val finalStatus = if (verifiedCompletedCount >= ordered.size && ordered.isNotEmpty() && meetsDuration) {
                    ProjectStatus.READY.name
                } else {
                    ProjectStatus.GENERATING.name
                }
                repository.updateProjectFields(
                    project.id,
                    mapOf(
                        "status" to finalStatus,
                        "actualDurationSec" to verifiedDurationSec
                    )
                )

                _queueState.value = _queueState.value.copy(
                    isRunning = false,
                    activeSceneIndex = -1,
                    statusMessage = "Queue finished"
                )
            } catch (e: CancellationException) {
                _queueState.value = _queueState.value.copy(isRunning = false)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Production queue error", e)
                _queueState.value = _queueState.value.copy(
                    isRunning = false,
                    lastError = e.localizedMessage ?: "Production error"
                )
            }
        }
    }

    suspend fun renderSingleSceneWithRetry(
        project: MovieProject,
        scene: MovieScene,
        characters: List<CharacterProfile>,
        dialect: VoiceDialect,
        engineId: String
    ): Result<Unit> {
        val jobId = repository.createProductionJob(
            project.id,
            ProductionJob(
                sceneId = scene.id,
                taskType = JobTaskType.VIDEO.name,
                status = JobStatus.RUNNING.name,
                progress = 10L
            )
        ).getOrNull()

        repository.updateSceneFields(
            project.id,
            scene.id,
            mapOf("status" to SceneStatus.GENERATING.name)
        )

        var attempt = 0
        var lastError: Throwable? = null
        val engine = engineRegistry.resolveEngine(engineId.ifBlank { scene.engineId })

        while (attempt < MAX_RETRIES) {
            try {
                _queueState.value = _queueState.value.copy(
                    activeSceneIndex = scene.orderIndex.toInt(),
                    statusMessage = "Rendering Scene ${scene.orderIndex + 1} (Attempt ${attempt + 1}/$MAX_RETRIES)..."
                )

                val videoResult = engine.generateSceneVideo(
                    VideoGenerationRequest(
                        projectId = project.id,
                        scene = scene,
                        characters = characters,
                        worldBuilding = project.worldBuilding,
                        aspectRatio = project.aspectRatioEnum
                    )
                )

                val generated = videoResult.getOrElse { throw it }

                // Voice synthesis (non-blocking warning if TTS pack missing, never fakes)
                val leadChar = characters.firstOrNull { scene.characterIds.contains(it.id) }
                val voiceResult = if (scene.narration.isNotBlank() || scene.dialogue.isNotBlank()) {
                    voiceStudio.synthesizeSceneVoice(project.id, scene, leadChar, dialect)
                } else null

                val updates = mutableMapOf<String, Any>(
                    "status" to SceneStatus.COMPLETED.name,
                    "videoClipPath" to generated.videoClipPath,
                    "engineId" to engine.info.id,
                    "retryCount" to attempt.toLong()
                )
                if (generated.keyframePath.isNotBlank()) {
                    updates["keyframePath"] = generated.keyframePath
                }
                voiceResult?.getOrNull()?.let { audioPath ->
                    updates["audioClipPath"] = audioPath
                }

                repository.updateSceneFields(project.id, scene.id, updates)
                repository.incrementDailyAiCalls()
                jobId?.let {
                    repository.updateProductionJob(project.id, it, JobStatus.COMPLETED, 100L, attempt.toLong())
                }

                _queueState.value = _queueState.value.copy(
                    completedCount = _queueState.value.completedCount + 1,
                    lastError = null
                )
                return Result.success(Unit)
            } catch (e: CancellationException) {
                jobId?.let {
                    repository.updateProductionJob(project.id, it, JobStatus.CANCELLED, 0L, attempt.toLong())
                }
                throw e
            } catch (e: Exception) {
                lastError = e
                attempt++
                Log.w(TAG, "Scene ${scene.orderIndex + 1} failed attempt $attempt", e)
                if (attempt < MAX_RETRIES) {
                    val msg = e.localizedMessage.orEmpty().lowercase()
                    val quotaHit = msg.contains("429") || msg.contains("quota") ||
                        msg.contains("rate limit") || msg.contains("resource_exhausted") ||
                        msg.contains("exceeded")
                    delay(if (quotaHit) 20000L * attempt else 5000L * attempt)
                }
            }
        }

        val errMsg = lastError?.localizedMessage ?: "Scene generation failed after $MAX_RETRIES attempts"
        repository.updateSceneFields(
            project.id,
            scene.id,
            mapOf(
                "status" to SceneStatus.FAILED.name,
                "errorMessage" to errMsg.take(500),
                "retryCount" to attempt.toLong()
            )
        )
        jobId?.let {
            repository.updateProductionJob(project.id, it, JobStatus.FAILED, 0L, attempt.toLong(), errMsg)
        }
        _queueState.value = _queueState.value.copy(lastError = errMsg)
        return Result.failure(lastError ?: IllegalStateException(errMsg))
    }

    fun pause() {
        _queueState.value = _queueState.value.copy(isPaused = true)
    }

    fun cancel() {
        activeJob?.cancel()
        _queueState.value = _queueState.value.copy(isRunning = false, isPaused = false, activeSceneIndex = -1)
    }
}

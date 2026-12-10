package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ProjectStatus {
    DRAFT, PLANNING, GENERATING, READY, EXPORTED, ERROR;

    companion object {
        fun safeValueOf(raw: String?): ProjectStatus =
            entries.firstOrNull { it.name == raw } ?: DRAFT
    }
}

enum class SceneStatus {
    PENDING, QUEUED, GENERATING, COMPLETED, FAILED;

    companion object {
        fun safeValueOf(raw: String?): SceneStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class TransitionType(val labelEn: String, val labelAr: String) {
    CUT("Cut", "قطع مباشر"),
    FADE("Fade", "تلاشي سينمائي"),
    DISSOLVE("Dissolve", "مزج متدرج");

    companion object {
        fun safeValueOf(raw: String?): TransitionType =
            entries.firstOrNull { it.name == raw } ?: FADE
    }
}

enum class AspectRatioOption(val wire: String, val widthRatio: Int, val heightRatio: Int) {
    LANDSCAPE_16_9("16:9", 16, 9),
    PORTRAIT_9_16("9:16", 9, 16),
    SQUARE_1_1("1:1", 1, 1);

    companion object {
        fun safeFromWire(raw: String?): AspectRatioOption =
            entries.firstOrNull { it.wire == raw } ?: LANDSCAPE_16_9
    }
}

enum class MovieDurationTarget(val seconds: Int, val labelEn: String, val labelAr: String, val recommendedScenes: Int) {
    ONE_MIN(60, "1 min", "1 دقيقة", 6),
    THREE_MIN(180, "3 min", "3 دقائق", 12),
    FIVE_MIN(300, "5 min", "5 دقائق", 18),
    SEVEN_MIN(420, "7 min", "7 دقائق", 24),
    TEN_MIN(600, "10 min", "10 دقائق", 30)
}

enum class JobTaskType {
    KEYFRAME, VIDEO, VOICE, COMPOSE, EXPORT;

    companion object {
        fun safeValueOf(raw: String?): JobTaskType =
            entries.firstOrNull { it.name == raw } ?: VIDEO
    }
}

enum class JobStatus {
    QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED;

    companion object {
        fun safeValueOf(raw: String?): JobStatus =
            entries.firstOrNull { it.name == raw } ?: QUEUED
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val language: String = "ar",
    val preferredEngineId: String = "gemini_motion",
    val dailyAiCalls: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "displayName" to displayName.ifBlank { "Filmmaker" }.take(80),
        "language" to if (language == "en") "en" else "ar",
        "preferredEngineId" to preferredEngineId.ifBlank { "gemini_motion" }.take(64),
        "dailyAiCalls" to dailyAiCalls.coerceAtLeast(0L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class MovieProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val prompt: String = "",
    val targetDurationSec: Long = 60L,
    val actualDurationSec: Long = 0L,
    val aspectRatio: String = "16:9",
    val status: String = ProjectStatus.DRAFT.name,
    val storyline: String = "",
    val worldBuilding: String = "",
    val musicMood: String = "",
    val language: String = "ar",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: ProjectStatus get() = ProjectStatus.safeValueOf(status)
    val aspectRatioEnum: AspectRatioOption get() = AspectRatioOption.safeFromWire(aspectRatio)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "title" to title.ifBlank { "Untitled Film" }.take(120),
        "prompt" to prompt.ifBlank { "Cinematic AI film" }.take(4000),
        "targetDurationSec" to targetDurationSec.coerceIn(30L, 900L),
        "actualDurationSec" to actualDurationSec.coerceIn(0L, 1200L),
        "aspectRatio" to aspectRatioEnum.wire,
        "status" to statusEnum.name,
        "storyline" to storyline.take(8000),
        "worldBuilding" to worldBuilding.take(4000),
        "musicMood" to musicMood.take(200),
        "language" to if (language == "en") "en" else "ar",
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class CharacterProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val name: String = "",
    val role: String = "Character",
    val ageAppearance: String = "Adult",
    val facialFeatures: String = "",
    val hairStyleColor: String = "",
    val outfit: String = "",
    val voiceStyle: String = "Standard",
    val voicePitch: Double = 1.0,
    val voiceRate: Double = 1.0,
    val visualSeedPrompt: String = "",
    val portraitPath: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> {
        val base = mutableMapOf<String, Any>(
            "userId" to userId,
            "projectId" to projectId,
            "name" to name.ifBlank { "Character" }.take(100),
            "role" to role.ifBlank { "Supporting" }.take(100),
            "ageAppearance" to ageAppearance.ifBlank { "Adult" }.take(60),
            "facialFeatures" to facialFeatures.take(500),
            "hairStyleColor" to hairStyleColor.take(300),
            "outfit" to outfit.take(500),
            "voiceStyle" to voiceStyle.take(200),
            "voicePitch" to voicePitch.coerceIn(0.5, 2.0),
            "voiceRate" to voiceRate.coerceIn(0.5, 2.0),
            "visualSeedPrompt" to visualSeedPrompt.take(1000),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!portraitPath.isNullOrBlank()) {
            base["portraitPath"] = portraitPath.take(500)
        }
        return base
    }
}

@Keep
@IgnoreExtraProperties
data class MovieScene(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val orderIndex: Long = 0L,
    val title: String = "",
    val cinematicPrompt: String = "",
    val location: String = "",
    val cameraMovement: String = "Slow Dolly In",
    val dialogue: String = "",
    val narration: String = "",
    val soundEffects: String = "",
    val subtitleText: String = "",
    val durationSec: Long = 10L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 10_000L,
    val transitionType: String = TransitionType.FADE.name,
    val engineId: String = "gemini_motion",
    val status: String = SceneStatus.PENDING.name,
    val characterIds: List<String> = emptyList(),
    val keyframePath: String? = null,
    val videoClipPath: String? = null,
    val audioClipPath: String? = null,
    val errorMessage: String? = null,
    val retryCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: SceneStatus get() = SceneStatus.safeValueOf(status)
    val transitionEnum: TransitionType get() = TransitionType.safeValueOf(transitionType)
    val effectiveDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(1000L)

    fun toCreateMap(): Map<String, Any> {
        val clampedDuration = durationSec.coerceIn(2L, 60L)
        val base = mutableMapOf<String, Any>(
            "userId" to userId,
            "projectId" to projectId,
            "orderIndex" to orderIndex.coerceIn(0L, 200L),
            "title" to title.ifBlank { "Scene ${orderIndex + 1}" }.take(150),
            "cinematicPrompt" to cinematicPrompt.ifBlank { "Cinematic wide shot" }.take(3000),
            "location" to location.take(300),
            "cameraMovement" to cameraMovement.take(150),
            "dialogue" to dialogue.take(2000),
            "narration" to narration.take(2000),
            "soundEffects" to soundEffects.take(500),
            "subtitleText" to subtitleText.take(1000),
            "durationSec" to clampedDuration,
            "trimStartMs" to trimStartMs.coerceIn(0L, 60_000L),
            "trimEndMs" to trimEndMs.coerceIn(0L, 60_000L).let { if (it <= trimStartMs) clampedDuration * 1000L else it },
            "transitionType" to transitionEnum.name,
            "engineId" to engineId.ifBlank { "gemini_motion" }.take(64),
            "status" to statusEnum.name,
            "characterIds" to characterIds.take(10),
            "retryCount" to retryCount.coerceIn(0L, 10L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!keyframePath.isNullOrBlank()) base["keyframePath"] = keyframePath.take(500)
        if (!videoClipPath.isNullOrBlank()) base["videoClipPath"] = videoClipPath.take(500)
        if (!audioClipPath.isNullOrBlank()) base["audioClipPath"] = audioClipPath.take(500)
        if (!errorMessage.isNullOrBlank()) base["errorMessage"] = errorMessage.take(500)
        return base
    }
}

@Keep
@IgnoreExtraProperties
data class DirectorMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val role: String = "user",
    val text: String = "",
    val actionSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> {
        val base = mutableMapOf<String, Any>(
            "userId" to userId,
            "projectId" to projectId,
            "role" to if (role == "director") "director" else "user",
            "text" to text.ifBlank { "..." }.take(6000),
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (!actionSummary.isNullOrBlank()) base["actionSummary"] = actionSummary.take(500)
        return base
    }
}

@Keep
@IgnoreExtraProperties
data class ProductionJob(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val sceneId: String = "",
    val taskType: String = JobTaskType.VIDEO.name,
    val status: String = JobStatus.QUEUED.name,
    val progress: Long = 0L,
    val retryCount: Long = 0L,
    val errorLog: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val taskTypeEnum: JobTaskType get() = JobTaskType.safeValueOf(taskType)
    val statusEnum: JobStatus get() = JobStatus.safeValueOf(status)

    fun toCreateMap(): Map<String, Any> {
        val base = mutableMapOf<String, Any>(
            "userId" to userId,
            "projectId" to projectId,
            "sceneId" to sceneId.ifBlank { "project" }.take(128),
            "taskType" to taskTypeEnum.name,
            "status" to statusEnum.name,
            "progress" to progress.coerceIn(0L, 100L),
            "retryCount" to retryCount.coerceIn(0L, 10L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!errorLog.isNullOrBlank()) base["errorLog"] = errorLog.take(1000)
        return base
    }
}

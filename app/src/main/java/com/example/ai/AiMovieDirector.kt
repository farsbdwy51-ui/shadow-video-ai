package com.example.ai

import android.util.Log
import com.example.model.CharacterProfile
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.SceneStatus
import com.example.model.TransitionType
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class GeneratedMoviePlan(
    val title: String,
    val storyline: String,
    val worldBuilding: String,
    val musicMood: String,
    val characters: List<CharacterProfile>,
    val scenes: List<MovieScene>
)

data class DirectorActionPlan(
    val replyText: String,
    val actionType: String, // UPDATE_SCENE, REGENERATE_SCENE, ADD_SCENE, UPDATE_CHARACTER, UPDATE_MUSIC, CHANGE_DURATION, GENERAL_REPLY
    val targetSceneOrder: Int,
    val targetCharacterName: String,
    val updatedPrompt: String,
    val updatedOutfit: String,
    val updatedMusicMood: String,
    val updatedDurationSec: Int,
    val newSceneTitle: String,
    val newScenePrompt: String,
    val newSceneLocation: String,
    val newSceneCamera: String,
    val newSceneDialogue: String,
    val newSceneNarration: String,
    val newSceneDurationSec: Int
)

class AiMovieDirector {

    companion object {
        private const val TAG = "AiMovieDirector"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )

        fun recommendedSceneCountForDuration(targetDurationSec: Int): Int = when {
            targetDurationSec <= 60 -> 6
            targetDurationSec <= 180 -> 12
            targetDurationSec <= 300 -> 18
            targetDurationSec <= 420 -> 24
            else -> 30
        }

        fun reconcileSceneDurations(scenes: List<MovieScene>, targetDurationSec: Int): List<MovieScene> {
            if (scenes.isEmpty()) return scenes
            val clampedTarget = targetDurationSec.coerceIn(30, 900)
            val currentSum = scenes.sumOf { it.durationSec.toInt().coerceIn(4, 60) }
            if (currentSum == clampedTarget) return scenes

            val ratio = clampedTarget.toDouble() / currentSum.coerceAtLeast(1)
            val adjusted = scenes.map { scene ->
                val scaled = (scene.durationSec * ratio).toInt().coerceIn(2, 60)
                scene.copy(
                    durationSec = scaled.toLong(),
                    trimStartMs = 0L,
                    trimEndMs = scaled * 1000L
                )
            }.toMutableList()

            var diff = clampedTarget - adjusted.sumOf { it.durationSec.toInt() }
            var idx = 0
            var guard = 0
            while (diff != 0 && guard < 1000) {
                val i = idx % adjusted.size
                val cur = adjusted[i].durationSec.toInt()
                if (diff > 0 && cur < 60) {
                    val next = cur + 1
                    adjusted[i] = adjusted[i].copy(durationSec = next.toLong(), trimEndMs = next * 1000L)
                    diff--
                } else if (diff < 0 && cur > 2) {
                    val next = cur - 1
                    adjusted[i] = adjusted[i].copy(durationSec = next.toLong(), trimEndMs = next * 1000L)
                    diff++
                }
                idx++
                guard++
            }
            return adjusted
        }

        fun parseMoviePlanJson(
            jsonString: String,
            targetDurationSec: Int,
            engineId: String
        ): GeneratedMoviePlan {
            val root = JSONObject(jsonString)
            val title = root.optString("title", "Untitled AI Film").ifBlank { "Untitled AI Film" }.take(120)
            val storyline = root.optString("storyline", "").take(8000)
            val worldBuilding = root.optString("worldBuilding", "").take(4000)
            val musicMood = root.optString("musicMood", "Epic Cinematic Score").take(200)

            val charList = mutableListOf<CharacterProfile>()
            val charArr = root.optJSONArray("characters") ?: JSONArray()
            for (i in 0 until charArr.length()) {
                val c = charArr.optJSONObject(i) ?: continue
                val tempId = c.optString("tempId", "char_${i + 1}").ifBlank { "char_${i + 1}" }
                charList.add(
                    CharacterProfile(
                        id = tempId,
                        name = c.optString("name", "Character ${i + 1}").take(100),
                        role = c.optString("role", "Lead").take(100),
                        ageAppearance = c.optString("ageAppearance", "30s").take(60),
                        facialFeatures = c.optString("facialFeatures", "").take(500),
                        hairStyleColor = c.optString("hairStyleColor", "").take(300),
                        outfit = c.optString("outfit", "").take(500),
                        voiceStyle = c.optString("voiceStyle", "Dramatic").take(200),
                        voicePitch = c.optDouble("voicePitch", 1.0).coerceIn(0.6, 1.5),
                        voiceRate = c.optDouble("voiceRate", 1.0).coerceIn(0.7, 1.3),
                        visualSeedPrompt = c.optString("visualSeedPrompt", "").take(1000)
                    )
                )
            }

            val sceneList = mutableListOf<MovieScene>()
            val sceneArr = root.optJSONArray("scenes") ?: JSONArray()
            for (i in 0 until sceneArr.length()) {
                val s = sceneArr.optJSONObject(i) ?: continue
                val dur = s.optInt("durationSec", 15).coerceIn(5, 60)
                val charIdsArr = s.optJSONArray("characterIds") ?: JSONArray()
                val charIds = (0 until charIdsArr.length()).mapNotNull { j ->
                    charIdsArr.optString(j).takeIf { it.isNotBlank() }
                }.take(10)

                sceneList.add(
                    MovieScene(
                        orderIndex = i.toLong(),
                        title = s.optString("title", "Scene ${i + 1}").take(150),
                        cinematicPrompt = s.optString("cinematicPrompt", "Cinematic wide shot").take(3000),
                        location = s.optString("location", "").take(300),
                        cameraMovement = s.optString("cameraMovement", "Slow Dolly In").take(150),
                        dialogue = s.optString("dialogue", "").take(2000),
                        narration = s.optString("narration", "").take(2000),
                        soundEffects = s.optString("soundEffects", "").take(500),
                        subtitleText = s.optString("subtitleText", s.optString("narration", "")).take(1000),
                        durationSec = dur.toLong(),
                        trimStartMs = 0L,
                        trimEndMs = dur * 1000L,
                        transitionType = TransitionType.safeValueOf(s.optString("transitionType", "FADE")).name,
                        engineId = engineId,
                        status = SceneStatus.PENDING.name,
                        characterIds = charIds
                    )
                )
            }

            val reconciled = reconcileSceneDurations(sceneList, targetDurationSec)
            return GeneratedMoviePlan(
                title = title,
                storyline = storyline,
                worldBuilding = worldBuilding,
                musicMood = musicMood,
                characters = charList,
                scenes = reconciled
            )
        }

        fun parseDirectorActionJson(jsonString: String): DirectorActionPlan {
            val obj = JSONObject(jsonString)
            return DirectorActionPlan(
                replyText = obj.optString("replyText", "Done."),
                actionType = obj.optString("actionType", "GENERAL_REPLY"),
                targetSceneOrder = obj.optInt("targetSceneOrder", -1),
                targetCharacterName = obj.optString("targetCharacterName", ""),
                updatedPrompt = obj.optString("updatedPrompt", ""),
                updatedOutfit = obj.optString("updatedOutfit", ""),
                updatedMusicMood = obj.optString("updatedMusicMood", ""),
                updatedDurationSec = obj.optInt("updatedDurationSec", 0),
                newSceneTitle = obj.optString("newSceneTitle", ""),
                newScenePrompt = obj.optString("newScenePrompt", ""),
                newSceneLocation = obj.optString("newSceneLocation", ""),
                newSceneCamera = obj.optString("newSceneCamera", "Tracking Shot"),
                newSceneDialogue = obj.optString("newSceneDialogue", ""),
                newSceneNarration = obj.optString("newSceneNarration", ""),
                newSceneDurationSec = obj.optInt("newSceneDurationSec", 15).coerceIn(5, 60)
            )
        }
    }

    private val moviePlanSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Cinematic title of the movie"),
            "storyline" to Schema.string("Complete 3-act narrative synopsis"),
            "worldBuilding" to Schema.string("Visual world, era, lighting, color grading, and architecture style"),
            "musicMood" to Schema.string("Orchestral/ambient music direction"),
            "characters" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "tempId" to Schema.string("Short ID like char_1"),
                        "name" to Schema.string("Character full name"),
                        "role" to Schema.string("Protagonist, Antagonist, Mentor, etc."),
                        "ageAppearance" to Schema.string("Visual age appearance"),
                        "facialFeatures" to Schema.string("Exact locked facial features for consistency"),
                        "hairStyleColor" to Schema.string("Exact hair style and color"),
                        "outfit" to Schema.string("Signature costume/outfit details"),
                        "voiceStyle" to Schema.string("Voice tone and accent"),
                        "voicePitch" to Schema.double("Pitch between 0.7 and 1.3"),
                        "voiceRate" to Schema.double("Speech rate between 0.8 and 1.2"),
                        "visualSeedPrompt" to Schema.string("Consistent visual English descriptor prompt")
                    )
                ),
                description = "Recurring characters (2 to 5 characters)"
            ),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string("Scene title"),
                        "cinematicPrompt" to Schema.string("Detailed English visual prompt for AI image/video generation"),
                        "location" to Schema.string("Scene location"),
                        "cameraMovement" to Schema.string("One of: Slow Dolly In, Pan Left, Pan Right, Aerial Crane, Tracking Shot, Static Dramatic"),
                        "dialogue" to Schema.string("Character dialogue in the requested language"),
                        "narration" to Schema.string("Voiceover narration in the requested language"),
                        "soundEffects" to Schema.string("Foley and ambient SFX cues"),
                        "subtitleText" to Schema.string("Short readable subtitle line"),
                        "durationSec" to Schema.integer("Scene duration in seconds (10 to 30)"),
                        "transitionType" to Schema.enumeration(listOf("CUT", "FADE", "DISSOLVE")),
                        "characterIds" to Schema.array(items = Schema.string("Matching tempId from characters"))
                    )
                ),
                description = "Ordered sequence of connected scenes covering the target movie duration"
            )
        )
    )

    private val chatActionSchema = Schema.obj(
        properties = mapOf(
            "replyText" to Schema.string("Friendly director response in the user's language"),
            "actionType" to Schema.enumeration(
                listOf(
                    "UPDATE_SCENE",
                    "REGENERATE_SCENE",
                    "ADD_SCENE",
                    "UPDATE_CHARACTER",
                    "UPDATE_MUSIC",
                    "CHANGE_DURATION",
                    "GENERAL_REPLY"
                )
            ),
            "targetSceneOrder" to Schema.integer("0-based scene index if targeting a scene, else -1"),
            "targetCharacterName" to Schema.string("Character name if updating character, else empty"),
            "updatedPrompt" to Schema.string("Updated English visual prompt if updating scene, else empty"),
            "updatedOutfit" to Schema.string("Updated character outfit description if changing outfit, else empty"),
            "updatedMusicMood" to Schema.string("Updated music mood if changing music, else empty"),
            "updatedDurationSec" to Schema.integer("New total target movie duration in seconds if changing length, else 0"),
            "newSceneTitle" to Schema.string("Title for newly inserted scene if ADD_SCENE"),
            "newScenePrompt" to Schema.string("Detailed English visual prompt if ADD_SCENE"),
            "newSceneLocation" to Schema.string("Location if ADD_SCENE"),
            "newSceneCamera" to Schema.string("Camera movement if ADD_SCENE"),
            "newSceneDialogue" to Schema.string("Dialogue if ADD_SCENE"),
            "newSceneNarration" to Schema.string("Narration if ADD_SCENE"),
            "newSceneDurationSec" to Schema.integer("Duration in seconds (10-30) if ADD_SCENE")
        )
    )

    private fun moviePlanConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = moviePlanSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun chatActionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = chatActionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    // Free-tier model chain: the model with the highest free daily allowance first
    // (15 RPM / 500 RPD on this project), then the next free text model, then the heavier one.
    private val planModelChain by lazy {
        listOf(
            Firebase.ai.generativeModel(
                modelName = "gemini-3.5-flash-lite",
                generationConfig = moviePlanConfig(ThinkingLevel.MINIMAL)
            ),
            Firebase.ai.generativeModel(
                modelName = "gemini-3.1-flash-lite",
                generationConfig = moviePlanConfig(ThinkingLevel.MINIMAL)
            ),
            Firebase.ai.generativeModel(
                modelName = "gemini-4-hydrogen",
                generationConfig = moviePlanConfig(ThinkingLevel.LOW)
            )
        )
    }

    private val chatModelChain by lazy {
        listOf(
            Firebase.ai.generativeModel(
                modelName = "gemini-3.5-flash-lite",
                generationConfig = chatActionConfig(ThinkingLevel.MINIMAL)
            ),
            Firebase.ai.generativeModel(
                modelName = "gemini-3.1-flash-lite",
                generationConfig = chatActionConfig(ThinkingLevel.MINIMAL)
            ),
            Firebase.ai.generativeModel(
                modelName = "gemini-4-hydrogen",
                generationConfig = chatActionConfig(ThinkingLevel.LOW)
            )
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        models: List<GenerativeModel>,
        block: suspend (GenerativeModel) -> T
    ): T {
        var lastError: Exception? = null
        for (index in models.indices) {
            try {
                val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
                return withTimeout(timeoutMs) { block(models[index]) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                Log.w(TAG, "Gemini model attempt ${index + 1} timed out; trying the next free model", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (!isTransientAiFailure(e)) throw e
                Log.w(TAG, "Gemini model attempt ${index + 1} hit a limit; trying the next free model", e)
                delay(2000L * (index + 1))
            }
        }
        throw lastError ?: IllegalStateException("All free Gemini models are busy right now. Try again in a minute.")
    }

    suspend fun generateMoviePlan(
        userPrompt: String,
        targetDurationSec: Int,
        aspectRatio: String,
        language: String,
        engineId: String,
        onStreamChunk: (String) -> Unit = {}
    ): GeneratedMoviePlan {
        val sceneCount = recommendedSceneCountForDuration(targetDurationSec)
        val langLabel = if (language == "ar") "Arabic" else "English"
        val directive = """
            You are an elite AI Cinema Movie Director & Screenwriter.
            Analyze the user's film request and build a complete production bible in JSON.
            User Request: "$userPrompt"
            Target Total Duration: $targetDurationSec seconds
            Aspect Ratio: $aspectRatio
            Story/Dialogue/Narration Language: $langLabel
            Required Scene Count: Generate $sceneCount connected cinematic scenes whose durationSec values sum closely to $targetDurationSec seconds.
            Requirements:
            - Keep character facial features, hair, age, and outfits richly detailed and consistent across scenes.
            - Write cinematicPrompt and visualSeedPrompt in vivid photographic English for visual generation engines (lighting, lens, composition, mood).
            - Write title, storyline, dialogue, narration, and subtitleText in $langLabel.
            - Ensure every scene connects narratively to the previous scene.
        """.trimIndent()

        val jsonString = runWithFallback(planModelChain) { model ->
            val sb = StringBuilder()
            model.generateContentStream(directive).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                    onStreamChunk(sb.toString())
                }
            }
            sb.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI Director returned an empty production plan.")
        }
        return parseMoviePlanJson(jsonString, targetDurationSec, engineId)
    }

    suspend fun interpretDirectorChat(
        userCommand: String,
        project: MovieProject,
        characters: List<CharacterProfile>,
        scenes: List<MovieScene>,
        historyMessages: List<Pair<String, String>>
    ): DirectorActionPlan {
        val contextSummary = buildString {
            appendLine("Active Movie: ${project.title} (Target: ${project.targetDurationSec}s, Music: ${project.musicMood}, Language: ${project.language})")
            appendLine("Characters:")
            characters.forEach { appendLine("- ${it.name} (${it.role}): outfit=${it.outfit}") }
            appendLine("Scenes (0-based index):")
            scenes.sortedBy { it.orderIndex }.forEach {
                appendLine("- #${it.orderIndex} (Scene ${it.orderIndex + 1}): ${it.title} [${it.durationSec}s, status=${it.status}]")
            }
            appendLine("User instruction: \"$userCommand\"")
            appendLine("Choose the single best actionType to modify the project non-destructively without losing other scenes.")
        }

        val chatHistory = historyMessages.takeLast(6).map { (role, text) ->
            content(if (role == "director") "model" else "user") { text(text) }
        }

        val jsonString = runWithFallback(chatModelChain) { model ->
            val chat = model.startChat(history = chatHistory)
            val sb = StringBuilder()
            chat.sendMessageStream(contextSummary).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) sb.append(delta)
            }
            sb.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI Chat Director returned an empty response.")
        }
        return parseDirectorActionJson(jsonString)
    }
}

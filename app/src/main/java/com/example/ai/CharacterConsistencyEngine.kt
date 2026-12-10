package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.MovieScene
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream

class CharacterConsistencyEngine(private val context: Context) {

    companion object {
        private const val TAG = "CharacterConsistency"
        private const val IMAGE_TIMEOUT_MS = 60_000L

        fun buildLockedCharacterPrompt(character: CharacterProfile): String {
            return buildString {
                append("Character Reference Portrait: ${character.name} (${character.role}). ")
                append("Age: ${character.ageAppearance}. ")
                if (character.facialFeatures.isNotBlank()) append("Face: ${character.facialFeatures}. ")
                if (character.hairStyleColor.isNotBlank()) append("Hair: ${character.hairStyleColor}. ")
                if (character.outfit.isNotBlank()) append("Outfit: ${character.outfit}. ")
                if (character.visualSeedPrompt.isNotBlank()) append("${character.visualSeedPrompt}. ")
                append("Cinematic dramatic studio lighting, ultra-detailed film still, 35mm anamorphic lens, consistent identity.")
            }
        }

        fun buildLockedScenePrompt(
            scene: MovieScene,
            characters: List<CharacterProfile>,
            worldBuilding: String
        ): String {
            val activeChars = characters.filter { c ->
                scene.characterIds.contains(c.id) ||
                    scene.cinematicPrompt.contains(c.name, ignoreCase = true)
            }
            return buildString {
                if (worldBuilding.isNotBlank()) {
                    append("Cinematic World & Lighting: $worldBuilding. ")
                }
                append("Scene: ${scene.cinematicPrompt}. ")
                if (scene.location.isNotBlank()) append("Location: ${scene.location}. ")
                if (scene.cameraMovement.isNotBlank()) append("Camera framing: ${scene.cameraMovement}. ")
                if (activeChars.isNotEmpty()) {
                    append("Maintain strict visual character consistency for: ")
                    activeChars.forEach { c ->
                        append("[${c.name}: ${c.ageAppearance}, ${c.facialFeatures}, hair ${c.hairStyleColor}, wearing ${c.outfit}] ")
                    }
                }
                append("Photorealistic cinema still, rich depth of field, zero text, zero watermarks.")
            }
        }
    }

    private fun createImageModel(aspectRatio: AspectRatioOption): GenerativeModel {
        val ratio = when (aspectRatio) {
            AspectRatioOption.LANDSCAPE_16_9 -> AspectRatio.LANDSCAPE_16x9
            AspectRatioOption.PORTRAIT_9_16 -> AspectRatio.PORTRAIT_9x16
            AspectRatioOption.SQUARE_1_1 -> AspectRatio.SQUARE_1x1
        }
        return Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(ratio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    suspend fun generateCharacterPortrait(
        projectId: String,
        character: CharacterProfile
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val prompt = buildLockedCharacterPrompt(character)
            val seed = character.id.ifBlank { character.name }.hashCode()
            val bitmap = withTimeoutOrNull(IMAGE_TIMEOUT_MS) {
                fetchFreeImage(prompt, AspectRatioOption.SQUARE_1_1, seed)
            } ?: geminiImage(prompt, AspectRatioOption.SQUARE_1_1, emptyList())
            ?: return@withContext Result.failure(IllegalStateException("No image service returned a portrait. Check the connection and try again."))

            val file = saveBitmap(projectId, "char_${character.id.ifBlank { character.name.hashCode().toString() }}.jpg", bitmap)
            Result.success(file.absolutePath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate character portrait", e)
            Result.failure(e)
        }
    }

    suspend fun generateConsistentSceneKeyframe(
        projectId: String,
        scene: MovieScene,
        characters: List<CharacterProfile>,
        worldBuilding: String,
        aspectRatio: AspectRatioOption
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val promptText = buildLockedScenePrompt(scene, characters, worldBuilding)

            val refBitmaps = characters
                .filter { c -> scene.characterIds.contains(c.id) && !c.portraitPath.isNullOrBlank() }
                .mapNotNull { c -> loadScaledBitmap(c.portraitPath!!) }
                .take(3)

            val seed = scene.id.ifBlank { scene.orderIndex.toString() }.hashCode()
            val bitmap = withTimeoutOrNull(IMAGE_TIMEOUT_MS) {
                fetchFreeImage(promptText, aspectRatio, seed)
            } ?: geminiImage(promptText, aspectRatio, refBitmaps)
            ?: return@withContext Result.failure(IllegalStateException("No image service returned a keyframe. Check the connection and try again."))

            val outFile = saveBitmap(projectId, "scene_${scene.id.ifBlank { scene.orderIndex.toString() }}_kf.jpg", bitmap)
            Result.success(outFile.absolutePath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate scene keyframe", e)
            Result.failure(e)
        }
    }

    private fun freeImageUrl(prompt: String, aspectRatio: AspectRatioOption, seed: Int): String {
        val (w, h) = when (aspectRatio) {
            AspectRatioOption.LANDSCAPE_16_9 -> 1280 to 720
            AspectRatioOption.PORTRAIT_9_16 -> 720 to 1280
            AspectRatioOption.SQUARE_1_1 -> 1024 to 1024
        }
        val encoded = java.net.URLEncoder.encode(prompt.take(1500), "UTF-8")
        return "https://image.pollinations.ai/prompt/$encoded?width=$w&height=$h&nologo=true&seed=$seed&model=flux"
    }

    // Free, keyless image generation. Used first because the project has no free Gemini image quota.
    private suspend fun fetchFreeImage(
        prompt: String,
        aspectRatio: AspectRatioOption,
        seed: Int
    ): Bitmap? {
        val url = try {
            freeImageUrl(prompt, aspectRatio, seed)
        } catch (e: Exception) {
            Log.w(TAG, "Could not build free image URL", e)
            return null
        }
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(150, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        repeat(3) { attempt ->
            try {
                val request = okhttp3.Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val bytes = response.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bitmap != null) return bitmap
                        }
                    } else {
                        Log.w(TAG, "Free image endpoint HTTP ${response.code} (attempt ${attempt + 1})")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Free image endpoint failed (attempt ${attempt + 1})", e)
            }
            if (attempt < 2) delay(6000L * (attempt + 1))
        }
        return null
    }

    private suspend fun geminiImage(prompt: String, aspectRatio: AspectRatioOption, refs: List<Bitmap>): Bitmap? {
        return try {
            val model = createImageModel(aspectRatio)
            withTimeout(IMAGE_TIMEOUT_MS) {
                val response = if (refs.isNotEmpty()) {
                    model.generateContent(
                        content {
                            refs.forEach { image(it) }
                            text("Use the attached character reference portraits to preserve exact facial identity, hair, and clothing. $prompt")
                        }
                    )
                } else {
                    model.generateContent(prompt)
                }
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini image model unavailable (free quota may be zero)", e)
            null
        }
    }

    private fun saveBitmap(projectId: String, fileName: String, bitmap: Bitmap): File {
        val dir = File(context.filesDir, "studio_media/$projectId").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        return file
    }

    private fun loadScaledBitmap(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }
}

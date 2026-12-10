package com.example.engine

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.model.CharacterProfile
import com.example.model.MovieScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.sin

enum class VoiceDialect(val tag: String, val labelAr: String, val labelEn: String) {
    AR_SA("ar-SA", "العربية الفصحى / الخليجية", "Arabic (Standard / Gulf)"),
    AR_EG("ar-EG", "العربية المصرية", "Arabic (Egyptian)"),
    AR_MA("ar-MA", "العربية المغاربية", "Arabic (Maghrebi)"),
    EN_US("en-US", "الإنجليزية الأمريكية", "English (US)"),
    EN_GB("en-GB", "الإنجليزية البريطانية", "English (UK)")
}

class AiVoiceStudio(private val context: Context) {

    companion object {
        private const val TAG = "AiVoiceStudio"
    }

    suspend fun synthesizeSceneVoice(
        projectId: String,
        scene: MovieScene,
        leadCharacter: CharacterProfile?,
        dialect: VoiceDialect,
        speechRateOverride: Float? = null,
        pitchOverride: Float? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val spokenText = buildString {
            if (scene.narration.isNotBlank()) append(scene.narration).append(". ")
            if (scene.dialogue.isNotBlank()) append(scene.dialogue)
        }.trim()

        if (spokenText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Scene has no narration or dialogue text."))
        }

        val outDir = File(context.filesDir, "studio_media/$projectId").apply { mkdirs() }
        val outFile = File(outDir, "scene_${scene.id.ifBlank { scene.orderIndex.toString() }}_voice.wav")
        if (outFile.exists()) outFile.delete()

        val pitch = (pitchOverride ?: leadCharacter?.voicePitch?.toFloat() ?: 1.0f).coerceIn(0.6f, 1.5f)
        val rate = (speechRateOverride ?: leadCharacter?.voiceRate?.toFloat() ?: 1.0f).coerceIn(0.6f, 1.5f)

        val ttsResult = synthesizeWithTts(spokenText, dialect, pitch, rate, outFile)
        if (ttsResult.isSuccess && outFile.exists() && outFile.length() > 44L) {
            return@withContext Result.success(outFile.absolutePath)
        }

        return@withContext Result.failure(
            ttsResult.exceptionOrNull() ?: IllegalStateException("Device TTS voice engine unavailable for ${dialect.tag}.")
        )
    }

    private suspend fun synthesizeWithTts(
        text: String,
        dialect: VoiceDialect,
        pitch: Float,
        rate: Float,
        outFile: File
    ): Result<Unit> {
        return try {
            withTimeout(25_000L) {
                suspendCancellableCoroutine { cont ->
                    var tts: TextToSpeech? = null
                    tts = TextToSpeech(context.applicationContext) { status ->
                        if (status != TextToSpeech.SUCCESS) {
                            if (cont.isActive) cont.resume(Result.failure(IllegalStateException("TTS initialization failed (code=$status)")))
                            tts?.shutdown()
                            return@TextToSpeech
                        }

                        val engine = tts ?: return@TextToSpeech
                        val requestedLocale = Locale.forLanguageTag(dialect.tag)
                        val langResult = engine.setLanguage(requestedLocale)
                        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                            // Fallback to base language (e.g., "ar" or "en") if dialect pack not installed
                            val baseResult = engine.setLanguage(Locale.forLanguageTag(dialect.tag.substringBefore("-")))
                            if (baseResult == TextToSpeech.LANG_MISSING_DATA || baseResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                                Log.w(TAG, "Locale ${dialect.tag} not installed; using engine default locale")
                            }
                        }

                        engine.setPitch(pitch)
                        engine.setSpeechRate(rate)
                        val utteranceId = UUID.randomUUID().toString()

                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {}
                            override fun onDone(id: String?) {
                                if (id == utteranceId && cont.isActive) {
                                    cont.resume(Result.success(Unit))
                                    engine.shutdown()
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                if (id == utteranceId && cont.isActive) {
                                    cont.resume(Result.failure(IllegalStateException("TTS synthesis failed.")))
                                    engine.shutdown()
                                }
                            }

                            override fun onError(id: String?, errorCode: Int) {
                                if (id == utteranceId && cont.isActive) {
                                    cont.resume(Result.failure(IllegalStateException("TTS synthesis error code=$errorCode")))
                                    engine.shutdown()
                                }
                            }
                        })

                        val params = Bundle()
                        val res = engine.synthesizeToFile(text, params, outFile, utteranceId)
                        if (res != TextToSpeech.SUCCESS && cont.isActive) {
                            cont.resume(Result.failure(IllegalStateException("TTS synthesizeToFile rejected request.")))
                            engine.shutdown()
                        }
                    }

                    cont.invokeOnCancellation {
                        try {
                            tts?.stop()
                            tts?.shutdown()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Synthesizes a genuine 16-bit PCM WAV ambient cinema score bed matching the requested music mood.
     */
    suspend fun generateCinemaScoreTrack(
        projectId: String,
        musicMood: String,
        durationSec: Int = 12
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val outDir = File(context.filesDir, "studio_media/$projectId").apply { mkdirs() }
            val outFile = File(outDir, "cinema_score_bed.wav")
            val sampleRate = 22050
            val clampedSec = durationSec.coerceIn(4, 30)
            val numSamples = sampleRate * clampedSec
            val moodLower = musicMood.lowercase()

            // Choose harmonic chord root & pulse tempo based on musicMood
            val (baseHz, fifthHz, pulseHz) = when {
                "epic" in moodLower || "حماس" in moodLower || "ملحم" in moodLower -> Triple(110.0, 164.81, 2.0)
                "tense" in moodLower || "thriller" in moodLower || "مطاردة" in moodLower -> Triple(92.5, 130.81, 3.0)
                "sad" in moodLower || "melanchol" in moodLower || "حزين" in moodLower -> Triple(130.81, 196.0, 0.5)
                else -> Triple(146.83, 220.0, 1.0)
            }

            val pcm = ByteArray(numSamples * 2)
            val bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate
                val env = 0.5 + 0.5 * sin(2.0 * PI * pulseHz * t - PI / 2.0)
                val fadeIn = (t / 0.8).coerceAtMost(1.0)
                val fadeOut = ((clampedSec - t) / 0.8).coerceAtMost(1.0).coerceAtLeast(0.0)
                val pad = sin(2.0 * PI * baseHz * t) * 0.45 +
                    sin(2.0 * PI * fifthHz * t) * 0.30 +
                    sin(2.0 * PI * (baseHz * 2.0) * t) * 0.15 * env
                val sample = (pad * 3600.0 * fadeIn * fadeOut).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                bb.putShort(sample)
            }

            FileOutputStream(outFile).use { fos ->
                fos.write(buildWavHeader(pcm.size, sampleRate, 1, 16))
                fos.write(pcm)
            }
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate score WAV", e)
            Result.failure(e)
        }
    }

    private fun buildWavHeader(pcmBytes: Int, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val totalDataLen = pcmBytes + 36
        val byteRate = sampleRate * channels * bitsPerSample / 8
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmBytes)
        }.array()
    }
}

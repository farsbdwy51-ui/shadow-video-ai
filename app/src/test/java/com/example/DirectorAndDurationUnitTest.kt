package com.example

import com.example.ai.AiMovieDirector
import com.example.ai.CharacterConsistencyEngine
import com.example.engine.MediaFileValidator
import com.example.engine.ProductionManager
import com.example.engine.QcSeverity
import com.example.engine.QualityControlEngine
import com.example.model.CharacterProfile
import com.example.model.MovieDurationTarget
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.SceneStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DirectorAndDurationUnitTest {

    private class FakeMediaValidator(
        private val validVideos: Set<String> = emptySet(),
        private val validAudios: Set<String> = emptySet()
    ) : MediaFileValidator {
        override fun isValidVideoFile(path: String?): Boolean = path != null && path in validVideos
        override fun isValidAudioFile(path: String?): Boolean = path != null && path in validAudios
    }

    @Test
    fun `reconcileSceneDurations hits all target movie lengths accurately`() {
        MovieDurationTarget.entries.forEach { target ->
            val count = AiMovieDirector.recommendedSceneCountForDuration(target.seconds)
            val sampleScenes = (0 until count).map { idx ->
                MovieScene(
                    id = "scene_$idx",
                    orderIndex = idx.toLong(),
                    title = "Scene ${idx + 1}",
                    durationSec = 15L,
                    trimStartMs = 0L,
                    trimEndMs = 15_000L
                )
            }
            val adjusted = AiMovieDirector.reconcileSceneDurations(sampleScenes, target.seconds)
            val totalSec = adjusted.sumOf { it.durationSec.toInt() }
            assertEquals("Failed target reconciliation for ${target.seconds}s", target.seconds, totalSec)
            assertTrue(adjusted.all { it.trimEndMs == it.durationSec * 1000L })
        }
    }

    @Test
    fun `parseMoviePlanJson parses characters scenes and normalizes duration to 60s`() {
        val json = """
            {
              "title": "سقوط الأندلس",
              "storyline": "ملحمة تاريخية في غرناطة عام 1492.",
              "worldBuilding": "قصور الحمراء، إضاءة شفقية ذهبية دافئة",
              "musicMood": "Epic Andalusian Oud & Orchestra",
              "characters": [
                {
                  "tempId": "char_1",
                  "name": "طارق الغرناطي",
                  "role": "Protagonist",
                  "ageAppearance": "32",
                  "facialFeatures": "sharp jawline, olive skin, dark beard",
                  "hairStyleColor": "wavy black hair",
                  "outfit": "embroidered dark crimson Andalusian cloak",
                  "voiceStyle": "deep calm baritone",
                  "voicePitch": 0.9,
                  "voiceRate": 0.95,
                  "visualSeedPrompt": "Andalusian nobleman warrior 1492"
                }
              ],
              "scenes": [
                {
                  "title": "أسوار غرناطة",
                  "cinematicPrompt": "Wide aerial crane shot over Alhambra palace at sunset",
                  "location": "Alhambra",
                  "cameraMovement": "Aerial Crane",
                  "dialogue": "لن ننسى هذه الأرض ما حيينا",
                  "narration": "في شتاء عام 1492...",
                  "soundEffects": "wind, distant drums",
                  "subtitleText": "في شتاء عام 1492...",
                  "durationSec": 20,
                  "transitionType": "FADE",
                  "characterIds": ["char_1"]
                },
                {
                  "title": "قاعة السلاطين",
                  "cinematicPrompt": "Candlelit courtyard hall with arches",
                  "location": "Court of the Lions",
                  "cameraMovement": "Slow Dolly In",
                  "dialogue": "القرار بيدكم يا أهل غرناطة",
                  "narration": "اجتمع الحكماء في القصر.",
                  "soundEffects": "echoing footsteps",
                  "subtitleText": "اجتمع الحكماء في القصر.",
                  "durationSec": 25,
                  "transitionType": "DISSOLVE",
                  "characterIds": ["char_1"]
                }
              ]
            }
        """.trimIndent()

        val plan = AiMovieDirector.parseMoviePlanJson(json, 60, "gemini_motion")
        assertEquals("سقوط الأندلس", plan.title)
        assertEquals(1, plan.characters.size)
        assertEquals("طارق الغرناطي", plan.characters.first().name)
        assertEquals(2, plan.scenes.size)
        assertEquals(60L, plan.scenes.sumOf { it.durationSec })
    }

    @Test
    fun `parseDirectorActionJson extracts non-destructive edit directives`() {
        val json = """
            {
              "replyText": "تم تحديث ملابس الشخصية الرئيسية وحفظ كافة المشاهد السابقة.",
              "actionType": "UPDATE_CHARACTER",
              "targetSceneOrder": -1,
              "targetCharacterName": "طارق",
              "updatedPrompt": "",
              "updatedOutfit": "درع حديدي منقوش بالفضة وعباءة زرقاء داكنة",
              "updatedMusicMood": "",
              "updatedDurationSec": 0,
              "newSceneTitle": "",
              "newScenePrompt": "",
              "newSceneLocation": "",
              "newSceneCamera": "Tracking Shot",
              "newSceneDialogue": "",
              "newSceneNarration": "",
              "newSceneDurationSec": 15
            }
        """.trimIndent()

        val action = AiMovieDirector.parseDirectorActionJson(json)
        assertEquals("UPDATE_CHARACTER", action.actionType)
        assertEquals("طارق", action.targetCharacterName)
        assertTrue(action.updatedOutfit.contains("درع حديدي"))
    }

    @Test
    fun `character consistency engine injects only matching character locks into scene prompt`() {
        val hero = CharacterProfile(
            id = "c1",
            name = "Tariq",
            ageAppearance = "30s",
            facialFeatures = "scar on left brow, intense amber eyes",
            hairStyleColor = "shoulder-length black hair",
            outfit = "navy velvet robe",
            visualSeedPrompt = "realistic 35mm cinema portrait"
        )
        val extra = CharacterProfile(
            id = "c2",
            name = "Unrelated Guard",
            outfit = "silver helmet"
        )
        val scene = MovieScene(
            id = "s1",
            title = "Courtyard Oath",
            cinematicPrompt = "Hero stands beneath stone arches in rain",
            location = "Alhambra Courtyard",
            cameraMovement = "Slow Dolly In",
            characterIds = listOf("c1")
        )

        val lockedPrompt = CharacterConsistencyEngine.buildLockedScenePrompt(
            scene = scene,
            characters = listOf(hero, extra),
            worldBuilding = "15th century Granada"
        )

        assertTrue(lockedPrompt.contains("Tariq"))
        assertTrue(lockedPrompt.contains("scar on left brow"))
        assertTrue(lockedPrompt.contains("navy velvet robe"))
        assertFalse(lockedPrompt.contains("Unrelated Guard"))
    }

    @Test
    fun `production manager never claims movie duration complete when scenes are incomplete`() {
        val validClip = File.createTempFile("shadow_scene_test", ".mp4").apply {
            writeBytes(ByteArray(2048) { 1 })
            deleteOnExit()
        }
        val scenes = listOf(
            MovieScene(
                id = "s1",
                durationSec = 30,
                trimStartMs = 0,
                trimEndMs = 30_000,
                status = SceneStatus.COMPLETED.name,
                videoClipPath = validClip.absolutePath
            ),
            MovieScene(id = "s2", durationSec = 30, trimStartMs = 0, trimEndMs = 30_000, status = SceneStatus.FAILED.name, videoClipPath = null),
            MovieScene(id = "s3", durationSec = 30, trimStartMs = 0, trimEndMs = 30_000, status = SceneStatus.PENDING.name, videoClipPath = null)
        )
        val verified = ProductionManager.computeVerifiedActualDurationSec(scenes)
        assertEquals(30L, verified)
    }

    @Test
    fun `quality control blocks missing clips and duration shortfall then passes when complete`() {
        val project = MovieProject(
            id = "proj_1",
            title = "Andalus",
            targetDurationSec = 60L
        )
        val incompleteScenes = listOf(
            MovieScene(
                id = "s1",
                orderIndex = 0,
                title = "Opening",
                cinematicPrompt = "Opening palace shot",
                dialogue = "Hello",
                subtitleText = "Hello",
                durationSec = 30L,
                trimEndMs = 30_000L,
                status = SceneStatus.COMPLETED.name,
                videoClipPath = "/fake/s1.mp4",
                audioClipPath = "/fake/s1.wav"
            ),
            MovieScene(
                id = "s2",
                orderIndex = 1,
                title = "Ending",
                cinematicPrompt = "Closing sunset shot",
                dialogue = "Farewell",
                subtitleText = "",
                durationSec = 30L,
                trimEndMs = 30_000L,
                status = SceneStatus.PENDING.name,
                videoClipPath = null,
                audioClipPath = null
            )
        )

        val qc = QualityControlEngine(
            FakeMediaValidator(
                validVideos = setOf("/fake/s1.mp4", "/fake/s2.mp4"),
                validAudios = setOf("/fake/s1.wav", "/fake/s2.wav")
            )
        )

        val blockedReport = qc.auditProject(project, incompleteScenes)
        assertFalse(blockedReport.isReadyForFinalExport)
        assertEquals(30, blockedReport.actualDurationSec)
        assertTrue(blockedReport.items.any { it.code == "INCOMPLETE_SCENES" && it.severity == QcSeverity.BLOCKER })
        assertTrue(blockedReport.items.any { it.code == "DURATION_SHORTFALL" && it.severity == QcSeverity.BLOCKER })
        assertTrue(blockedReport.items.any { it.code == "MISSING_SUBTITLES" && it.severity == QcSeverity.WARNING })

        val completeScenes = listOf(
            incompleteScenes[0],
            incompleteScenes[1].copy(
                status = SceneStatus.COMPLETED.name,
                videoClipPath = "/fake/s2.mp4",
                audioClipPath = "/fake/s2.wav",
                subtitleText = "Farewell"
            )
        )
        val readyReport = qc.auditProject(project, completeScenes)
        assertTrue(readyReport.isReadyForFinalExport)
        assertEquals(60, readyReport.actualDurationSec)
        assertEquals(0, readyReport.blockerCount)
        assertEquals(0, readyReport.warningCount)
    }
}

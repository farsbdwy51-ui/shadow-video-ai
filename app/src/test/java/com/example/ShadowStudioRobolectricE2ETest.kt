package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.LayoutDirection
import com.example.engine.EngineCapability
import com.example.engine.EngineInfo
import com.example.engine.EngineStatus
import com.example.engine.ProductionQueueState
import com.example.engine.QcCheckItem
import com.example.engine.QcReport
import com.example.engine.QcSeverity
import com.example.engine.VoiceDialect
import com.example.i18n.StudioLanguage
import com.example.i18n.stringsFor
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.MovieDurationTarget
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.SceneStatus
import com.example.model.UserProfile
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CharactersScreen
import com.example.ui.screens.DirectorAndNewMovieScreen
import com.example.ui.screens.EnginesScreen
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.ScenesScreen
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.theme.ShadowVideoTheme
import com.example.viewmodel.ExportUiState
import com.example.viewmodel.PlanningUiState
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShadowStudioRobolectricE2ETest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val verticalLazyColumnMatcher =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    @Before
    fun setupFirebase() {
        val ctx = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(ctx).isEmpty()) {
            FirebaseApp.initializeApp(ctx)
        }
    }

    @Test
    fun `auth screen renders Google Sign-In and toggles Arabic RTL to English LTR`() {
        var lang by mutableStateOf(StudioLanguage.AR)
        var capturedLayoutDir: LayoutDirection? = null

        composeTestRule.setContent {
            ShadowVideoTheme {
                CompositionLocalProvider(LocalLayoutDirection provides lang.layoutDirection) {
                    capturedLayoutDir = LocalLayoutDirection.current
                    AuthScreen(
                        language = lang,
                        onToggleLanguage = {
                            lang = if (lang == StudioLanguage.AR) StudioLanguage.EN else StudioLanguage.AR
                        },
                        onAuthSuccess = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(LayoutDirection.Rtl, capturedLayoutDir)
        composeTestRule.onNodeWithTag("google_sign_in_button").assertExists()
        composeTestRule.onNodeWithText("تسجيل الدخول بحساب Google").assertExists()

        composeTestRule.onNodeWithTag("auth_language_toggle").performClick()
        composeTestRule.waitForIdle()

        assertEquals(LayoutDirection.Ltr, capturedLayoutDir)
        composeTestRule.onNodeWithText("Sign in with Google").assertExists()
    }

    @Test
    fun `director screen creates 10 minute movie plan and verifies incomplete duration warning`() {
        var submittedPrompt = ""
        var submittedDuration: MovieDurationTarget? = null
        var submittedAspect: AspectRatioOption? = null

        val activeProject = MovieProject(
            id = "proj_andalus",
            title = "سقوط الأندلس",
            targetDurationSec = 600L,
            actualDurationSec = 30L,
            musicMood = "Epic Andalusian Score"
        )
        val partialScenes = listOf(
            MovieScene(
                id = "s1",
                orderIndex = 0,
                title = "أسوار غرناطة",
                durationSec = 30L,
                trimStartMs = 0L,
                trimEndMs = 30_000L,
                status = SceneStatus.COMPLETED.name,
                videoClipPath = "/tmp/nonexistent.mp4"
            )
        )
        val strings = stringsFor(StudioLanguage.AR)

        composeTestRule.setContent {
            ShadowVideoTheme {
                DirectorAndNewMovieScreen(
                    language = StudioLanguage.AR,
                    strings = strings,
                    activeProject = activeProject,
                    scenes = partialScenes,
                    chatMessages = emptyList(),
                    planningState = PlanningUiState.Idle,
                    queueState = ProductionQueueState(),
                    chatBusy = false,
                    onCreateMoviePlan = { p, d, a ->
                        submittedPrompt = p
                        submittedDuration = d
                        submittedAspect = a
                    },
                    onSendChatCommand = {},
                    onStartProduction = {},
                    onPauseProduction = {}
                )
            }
        }

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("generate_movie_plan_button"))
        composeTestRule.onNodeWithTag("generate_movie_plan_button").assertIsNotEnabled()

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("new_movie_prompt_input"))
        composeTestRule.onNodeWithTag("new_movie_prompt_input")
            .performTextReplacement("اصنع فيلماً تاريخياً عن سقوط الأندلس مدته 10 دقائق")
        composeTestRule.onNodeWithTag("duration_chip_600").performClick()
        composeTestRule.onNodeWithTag("aspect_chip_16:9").performClick()

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("generate_movie_plan_button"))
        composeTestRule.onNodeWithTag("generate_movie_plan_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertTrue(submittedPrompt.contains("الأندلس"))
        assertEquals(MovieDurationTarget.TEN_MIN, submittedDuration)
        assertEquals(AspectRatioOption.LANDSCAPE_16_9, submittedAspect)

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasText(strings.durationMismatchWarning))
        composeTestRule.onNodeWithText(strings.durationMismatchWarning).assertExists()
    }

    @Test
    fun `video editor multi-track timeline edits and voice synthesis work end to end`() {
        val scene0 = MovieScene(
            id = "s0",
            orderIndex = 0,
            title = "Opening Palace",
            cinematicPrompt = "Aerial view of Alhambra",
            subtitleText = "Granada awaits",
            durationSec = 15L,
            trimStartMs = 0L,
            trimEndMs = 15_000L
        )
        var voiceSynthesized = false
        var editsApplied = false

        composeTestRule.setContent {
            ShadowVideoTheme {
                VideoEditorScreen(
                    language = StudioLanguage.EN,
                    strings = stringsFor(StudioLanguage.EN),
                    activeProject = MovieProject(id = "p1", title = "Andalusia"),
                    scenes = listOf(scene0),
                    selectedDialect = VoiceDialect.AR_SA,
                    onSelectDialect = {},
                    onSynthesizeVoice = { voiceSynthesized = true },
                    onUpdateSceneEdits = { _, _, _, _, _, _ -> editsApplied = true },
                    onMoveScene = { _, _ -> },
                    onDeleteScene = {},
                    onRegenerateScene = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("timeline_clip_0").assertExists().performClick()
        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("save_scene_edits_button"))
        composeTestRule.onNodeWithTag("save_scene_edits_button").performScrollTo().performClick()

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("synthesize_voice_button"))
        composeTestRule.onNodeWithTag("synthesize_voice_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(editsApplied)
        assertTrue(voiceSynthesized)
    }

    @Test
    fun `characters screen renders locked character bibles and portrait action`() {
        val hero = CharacterProfile(
            id = "c1",
            name = "طارق",
            role = "Protagonist",
            ageAppearance = "32",
            facialFeatures = "Dark eyes",
            hairStyleColor = "Black",
            outfit = "Royal Cloak"
        )
        var portraitRequested = false

        composeTestRule.setContent {
            ShadowVideoTheme {
                CharactersScreen(
                    strings = stringsFor(StudioLanguage.EN),
                    characters = listOf(hero),
                    busyCharId = null,
                    onGeneratePortrait = { portraitRequested = true },
                    onAttachReferencePhoto = { _, _ -> },
                    onUpdateCharacter = { _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("character_card_c1").assertExists()
        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("gen_portrait_c1"))
        composeTestRule.onNodeWithTag("gen_portrait_c1").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(portraitRequested)
    }

    @Test
    fun `scenes screen renders scene cards and triggers single scene regeneration`() {
        val scene0 = MovieScene(
            id = "s0",
            orderIndex = 0,
            title = "Opening Palace",
            cinematicPrompt = "Aerial view of Alhambra",
            durationSec = 15L
        )
        var regenRequested = false

        composeTestRule.setContent {
            ShadowVideoTheme {
                ScenesScreen(
                    strings = stringsFor(StudioLanguage.EN),
                    scenes = listOf(scene0),
                    onRegenerateScene = { regenRequested = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("scene_card_0").assertExists()
        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("regenerate_scene_0"))
        composeTestRule.onNodeWithTag("regenerate_scene_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(regenRequested)
    }

    @Test
    fun `engines screen displays free quota monitor and honest offline status`() {
        val engines = listOf(
            EngineInfo(
                id = "gemini_motion",
                displayName = "Gemini Nano Banana + Motion",
                provider = "BUILT_IN",
                isFreeTier = true,
                isLocalOrOpenSource = false,
                requiresApiKey = false,
                quotaDescription = "Firebase AI Logic Free Tier",
                capabilities = setOf(EngineCapability.TEXT_TO_IMAGE, EngineCapability.IMAGE_TO_VIDEO),
                status = EngineStatus.ONLINE,
                statusDetail = "Ready"
            ),
            EngineInfo(
                id = "hf_wan",
                displayName = "Wan 2.1 (HuggingFace)",
                provider = "HUGGINGFACE",
                isFreeTier = true,
                isLocalOrOpenSource = true,
                requiresApiKey = true,
                quotaDescription = "Free Inference Tier",
                capabilities = setOf(EngineCapability.TEXT_TO_VIDEO),
                status = EngineStatus.AUTH_REQUIRED,
                statusDetail = "API token required"
            )
        )

        composeTestRule.setContent {
            ShadowVideoTheme {
                EnginesScreen(
                    language = StudioLanguage.EN,
                    engines = engines,
                    activeEngineId = "gemini_motion",
                    userProfile = UserProfile(dailyAiCalls = 7L),
                    onSelectEngine = {},
                    onRefreshEngines = {},
                    onSaveApiKey = { _, _ -> },
                    onAddCustomEngine = { _, _, _, _ -> },
                    onRemoveCustomEngine = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("quota_monitor_card").assertExists()
        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("engine_card_hf_wan"))
        composeTestRule.onNodeWithTag("engine_card_hf_wan").assertExists()
        composeTestRule.onNodeWithText("AUTH REQUIRED").assertExists()
    }

    @Test
    fun `export screen blocks export on QC failure until explicit draft override enabled`() {
        val blockedQc = QcReport(
            isReadyForFinalExport = false,
            actualDurationSec = 15,
            targetDurationSec = 60,
            completedSceneCount = 1,
            totalSceneCount = 2,
            items = listOf(
                QcCheckItem(
                    code = "DURATION_SHORTFALL",
                    titleEn = "Duration Below Target",
                    titleAr = "المدة ناقصة",
                    detailEn = "Missing 45s",
                    detailAr = "ناقص 45 ثانية",
                    severity = QcSeverity.BLOCKER
                )
            )
        )
        var exportedWithBypass: Boolean? = null

        composeTestRule.setContent {
            ShadowVideoTheme {
                ExportScreen(
                    language = StudioLanguage.EN,
                    project = MovieProject(id = "p1", title = "Andalus", targetDurationSec = 60L),
                    scenes = listOf(MovieScene(id = "s1", videoClipPath = "/tmp/clip.mp4")),
                    qcReport = blockedQc,
                    exportState = ExportUiState.Idle,
                    onRunQcAudit = {},
                    onStartExport = { _, bypass -> exportedWithBypass = bypass }
                )
            }
        }

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("export_mp4_button"))
        composeTestRule.onNodeWithTag("export_mp4_button").assertIsNotEnabled()

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("draft_override_switch"))
        composeTestRule.onNodeWithTag("draft_override_switch").performClick()

        composeTestRule.onNode(verticalLazyColumnMatcher)
            .performScrollToNode(hasTestTag("export_mp4_button"))
        composeTestRule.onNodeWithTag("export_mp4_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals(true, exportedWithBypass)
    }
}

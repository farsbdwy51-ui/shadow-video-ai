package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.AiMovieDirector
import com.example.ai.CharacterConsistencyEngine
import com.example.data.CustomEngineConfig
import com.example.data.SecureVault
import com.example.data.StudioRepository
import com.example.engine.AiVoiceStudio
import com.example.engine.BuiltInMotionVideoEngine
import com.example.engine.EngineInfo
import com.example.engine.ExportConfig
import com.example.engine.ExportEngine
import com.example.engine.ExportOutcome
import com.example.engine.ProductionManager
import com.example.engine.ProductionQueueState
import com.example.engine.QcReport
import com.example.engine.QualityControlEngine
import com.example.engine.VideoEngineRegistry
import com.example.engine.VoiceDialect
import com.example.i18n.StudioLanguage
import com.example.model.AspectRatioOption
import com.example.model.CharacterProfile
import com.example.model.DirectorMessage
import com.example.model.MovieDurationTarget
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.ProductionJob
import com.example.model.ProjectStatus
import com.example.model.SceneStatus
import com.example.model.TransitionType
import com.example.model.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface PlanningUiState {
    data object Idle : PlanningUiState
    data class Streaming(val charsGenerated: Int) : PlanningUiState
    data class Error(val message: String) : PlanningUiState
}

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Exporting(val progressPercent: Int) : ExportUiState
    data class Success(val outcome: ExportOutcome) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModel(
    private val appContext: Context,
    private val repository: StudioRepository,
    private val vault: SecureVault,
    private val aiDirector: AiMovieDirector,
    private val characterEngine: CharacterConsistencyEngine,
    private val engineRegistry: VideoEngineRegistry,
    private val voiceStudio: AiVoiceStudio,
    private val productionManager: ProductionManager,
    private val qcEngine: QualityControlEngine,
    private val exportEngine: ExportEngine,
    val currentUserId: String,
    val displayName: String
) : ViewModel() {

    companion object {
        private const val TAG = "StudioViewModel"

        fun provideFactory(
            context: Context,
            databaseId: String,
            currentUserId: String,
            displayName: String
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val appCtx = context.applicationContext
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(databaseId)
                val repo = StudioRepository(db)
                val vault = SecureVault(appCtx)
                val charEngine = CharacterConsistencyEngine(appCtx)
                val builtInEngine = BuiltInMotionVideoEngine(appCtx, charEngine)
                val registry = VideoEngineRegistry(builtInEngine, vault)
                val voice = AiVoiceStudio(appCtx)
                val prodMgr = ProductionManager(repo, registry, voice)
                StudioViewModel(
                    appContext = appCtx,
                    repository = repo,
                    vault = vault,
                    aiDirector = AiMovieDirector(),
                    characterEngine = charEngine,
                    engineRegistry = registry,
                    voiceStudio = voice,
                    productionManager = prodMgr,
                    qcEngine = QualityControlEngine(),
                    exportEngine = ExportEngine(appCtx),
                    currentUserId = currentUserId,
                    displayName = displayName
                )
            }
        }
    }

    val language: StateFlow<StudioLanguage> = vault.observeLanguage()
        .map { StudioLanguage.fromCode(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StudioLanguage.AR)

    val activeEngineId: StateFlow<String> = vault.observeActiveEngineId()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "gemini_motion")

    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            Log.w(TAG, "Profile observation error", error)
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val projectsState: StateFlow<UiState<List<MovieProject>>> = repository.observeProjects(currentUserId)
        .map<List<MovieProject>, UiState<List<MovieProject>>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            val root = fsErr ?: error
            emit(UiState.Error(root.message ?: "Failed to load projects"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    val characters: StateFlow<List<CharacterProfile>> = _selectedProjectId
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(emptyList())
            else repository.observeCharacters(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val scenes: StateFlow<List<MovieScene>> = _selectedProjectId
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(emptyList())
            else repository.observeScenes(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val chatMessages: StateFlow<List<DirectorMessage>> = _selectedProjectId
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(emptyList())
            else repository.observeChatMessages(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val productionJobs: StateFlow<List<ProductionJob>> = _selectedProjectId
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(emptyList())
            else repository.observeProductionJobs(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val queueState: StateFlow<ProductionQueueState> = productionManager.queueState

    private val _planningState = MutableStateFlow<PlanningUiState>(PlanningUiState.Idle)
    val planningState: StateFlow<PlanningUiState> = _planningState.asStateFlow()

    private val _chatBusy = MutableStateFlow(false)
    val chatBusy: StateFlow<Boolean> = _chatBusy.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _engineInfos = MutableStateFlow<List<EngineInfo>>(emptyList())
    val engineInfos: StateFlow<List<EngineInfo>> = _engineInfos.asStateFlow()

    private val _selectedDialect = MutableStateFlow(VoiceDialect.AR_SA)
    val selectedDialect: StateFlow<VoiceDialect> = _selectedDialect.asStateFlow()

    private val _qcReport = MutableStateFlow<QcReport?>(null)
    val qcReport: StateFlow<QcReport?> = _qcReport.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _portraitBusyCharId = MutableStateFlow<String?>(null)
    val portraitBusyCharId: StateFlow<String?> = _portraitBusyCharId.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(displayName, language.value.code)
        }
        viewModelScope.launch {
            vault.observeCustomEngines().collect { configs ->
                engineRegistry.syncCustomConfigs(configs)
                refreshEngines()
            }
        }
        viewModelScope.launch {
            projectsState.collect { state ->
                if (state is UiState.Success && _selectedProjectId.value == null && state.data.isNotEmpty()) {
                    _selectedProjectId.value = state.data.first().id
                }
            }
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun selectProject(projectId: String) {
        _selectedProjectId.value = projectId
        _qcReport.value = null
        _exportState.value = ExportUiState.Idle
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            val next = if (language.value == StudioLanguage.AR) StudioLanguage.EN else StudioLanguage.AR
            vault.saveLanguage(next.code)
            repository.updateUserLanguage(next.code)
            _selectedDialect.value = if (next == StudioLanguage.AR) VoiceDialect.AR_SA else VoiceDialect.EN_US
        }
    }

    fun setVoiceDialect(dialect: VoiceDialect) {
        _selectedDialect.value = dialect
    }

    fun setActiveEngine(engineId: String) {
        viewModelScope.launch {
            vault.saveActiveEngineId(engineId)
        }
    }

    fun refreshEngines() {
        viewModelScope.launch {
            _engineInfos.value = engineRegistry.refreshAllStatuses()
        }
    }

    fun saveEngineApiKey(engineId: String, key: String) {
        viewModelScope.launch {
            vault.saveEngineApiKey(engineId, key)
            refreshEngines()
            _statusBanner.value = if (language.value == StudioLanguage.AR) {
                "تم حفظ مفتاح المحرك بأمان داخل مخزن Android Keystore."
            } else {
                "API token encrypted & saved in Android Keystore."
            }
        }
    }

    fun addCustomEngine(name: String, endpointUrl: String, modelId: String, type: String) {
        viewModelScope.launch {
            val cleanId = "custom_${System.currentTimeMillis()}"
            vault.addCustomEngine(
                CustomEngineConfig(
                    id = cleanId,
                    name = name.trim(),
                    endpointUrl = endpointUrl.trim(),
                    engineType = type,
                    modelId = modelId.trim()
                )
            )
            refreshEngines()
        }
    }

    fun removeCustomEngine(engineId: String) {
        viewModelScope.launch {
            vault.removeCustomEngine(engineId)
            refreshEngines()
        }
    }

    fun createAndPlanMovie(
        prompt: String,
        targetDuration: MovieDurationTarget,
        aspectRatio: AspectRatioOption
    ) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            _planningState.value = PlanningUiState.Streaming(0)
            try {
                val langCode = language.value.code
                val engineId = activeEngineId.value

                val plan = aiDirector.generateMoviePlan(
                    userPrompt = prompt.trim(),
                    targetDurationSec = targetDuration.seconds,
                    aspectRatio = aspectRatio.wire,
                    language = langCode,
                    engineId = engineId
                ) { partial ->
                    _planningState.value = PlanningUiState.Streaming(partial.length)
                }

                val createRes = repository.createProject(
                    MovieProject(
                        userId = currentUserId,
                        title = plan.title,
                        prompt = prompt.trim(),
                        targetDurationSec = targetDuration.seconds.toLong(),
                        actualDurationSec = 0L,
                        aspectRatio = aspectRatio.wire,
                        status = ProjectStatus.PLANNING.name,
                        storyline = plan.storyline,
                        worldBuilding = plan.worldBuilding,
                        musicMood = plan.musicMood,
                        language = langCode
                    )
                )
                val projectId = createRes.getOrElse { throw it }

                val saveRes = repository.saveFullMoviePlan(
                    projectId = projectId,
                    projectUpdates = mapOf(
                        "title" to plan.title,
                        "storyline" to plan.storyline,
                        "worldBuilding" to plan.worldBuilding,
                        "musicMood" to plan.musicMood,
                        "status" to ProjectStatus.DRAFT.name
                    ),
                    characters = plan.characters,
                    scenes = plan.scenes
                )
                saveRes.getOrElse { throw it }

                repository.addChatMessage(
                    projectId,
                    DirectorMessage(
                        role = "user",
                        text = prompt.trim()
                    )
                )
                repository.addChatMessage(
                    projectId,
                    DirectorMessage(
                        role = "director",
                        text = if (langCode == "ar") {
                            "تم بناء خطة الفيلم «${plan.title}» (${plan.scenes.size} مشاهد، ${plan.characters.size} شخصيات، مدة مستهدفة ${targetDuration.labelAr}). يمكنك بدء الإنتاج أو تعديل أي تفصيل هنا."
                        } else {
                            "Production bible ready for \"${plan.title}\" (${plan.scenes.size} scenes, ${plan.characters.size} characters, target ${targetDuration.labelEn}). Start production or refine any detail via chat."
                        },
                        actionSummary = "${plan.scenes.size} scenes • ${plan.characters.size} characters"
                    )
                )

                repository.incrementDailyAiCalls()
                _selectedProjectId.value = projectId
                _planningState.value = PlanningUiState.Idle
            } catch (e: CancellationException) {
                _planningState.value = PlanningUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Movie planning failed", e)
                _planningState.value = PlanningUiState.Error(e.localizedMessage ?: "Planning failed")
            }
        }
    }

    fun sendDirectorChat(commandText: String) {
        val projectId = _selectedProjectId.value ?: return
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return
        if (commandText.isBlank()) return

        viewModelScope.launch {
            _chatBusy.value = true
            try {
                repository.addChatMessage(projectId, DirectorMessage(role = "user", text = commandText.trim()))
                val currentChars = characters.value
                val currentScenes = scenes.value
                val history = chatMessages.value.map { it.role to it.text }

                val action = aiDirector.interpretDirectorChat(
                    userCommand = commandText.trim(),
                    project = project,
                    characters = currentChars,
                    scenes = currentScenes,
                    historyMessages = history
                )

                var actionNote = action.actionType
                val ordered = currentScenes.sortedBy { it.orderIndex }

                when (action.actionType) {
                    "UPDATE_SCENE", "REGENERATE_SCENE" -> {
                        val idx = if (action.targetSceneOrder in ordered.indices) action.targetSceneOrder else 0
                        val target = ordered.getOrNull(idx)
                        if (target != null) {
                            val updates = mutableMapOf<String, Any>(
                                "status" to SceneStatus.PENDING.name
                            )
                            if (action.updatedPrompt.isNotBlank()) {
                                updates["cinematicPrompt"] = action.updatedPrompt.take(3000)
                            }
                            repository.updateSceneFields(projectId, target.id, updates)
                            if (action.actionType == "REGENERATE_SCENE") {
                                val updatedTarget = target.copy(
                                    cinematicPrompt = action.updatedPrompt.ifBlank { target.cinematicPrompt },
                                    keyframePath = null,
                                    videoClipPath = null
                                )
                                productionManager.renderSingleSceneWithRetry(
                                    project = project,
                                    scene = updatedTarget,
                                    characters = currentChars,
                                    dialect = _selectedDialect.value,
                                    engineId = activeEngineId.value
                                )
                            }
                            actionNote = "Scene #${idx + 1} updated"
                        }
                    }
                    "ADD_SCENE" -> {
                        val newOrder = (ordered.maxOfOrNull { it.orderIndex } ?: -1L) + 1L
                        val dur = action.newSceneDurationSec.coerceIn(5, 60).toLong()
                        repository.addScene(
                            projectId,
                            MovieScene(
                                orderIndex = newOrder,
                                title = action.newSceneTitle.ifBlank { "Scene ${newOrder + 1}" },
                                cinematicPrompt = action.newScenePrompt.ifBlank { commandText },
                                location = action.newSceneLocation,
                                cameraMovement = action.newSceneCamera.ifBlank { "Tracking Shot" },
                                dialogue = action.newSceneDialogue,
                                narration = action.newSceneNarration,
                                subtitleText = action.newSceneDialogue.ifBlank { action.newSceneNarration },
                                durationSec = dur,
                                trimStartMs = 0L,
                                trimEndMs = dur * 1000L,
                                transitionType = TransitionType.FADE.name,
                                engineId = activeEngineId.value,
                                status = SceneStatus.PENDING.name
                            )
                        )
                        actionNote = "Inserted Scene #${newOrder + 1}"
                    }
                    "UPDATE_CHARACTER" -> {
                        val targetChar = currentChars.firstOrNull {
                            it.name.contains(action.targetCharacterName, ignoreCase = true)
                        } ?: currentChars.firstOrNull()
                        if (targetChar != null && action.updatedOutfit.isNotBlank()) {
                            repository.updateCharacterFields(
                                projectId,
                                targetChar.id,
                                mapOf("outfit" to action.updatedOutfit.take(500))
                            )
                            actionNote = "Updated ${targetChar.name}"
                        }
                    }
                    "UPDATE_MUSIC" -> {
                        if (action.updatedMusicMood.isNotBlank()) {
                            repository.updateProjectFields(
                                projectId,
                                mapOf("musicMood" to action.updatedMusicMood.take(200))
                            )
                            voiceStudio.generateCinemaScoreTrack(projectId, action.updatedMusicMood, 14)
                            actionNote = "Music -> ${action.updatedMusicMood}"
                        }
                    }
                    "CHANGE_DURATION" -> {
                        val nextSec = action.updatedDurationSec.coerceIn(60, 600)
                        repository.updateProjectFields(
                            projectId,
                            mapOf("targetDurationSec" to nextSec.toLong())
                        )
                        val reconciled = AiMovieDirector.reconcileSceneDurations(ordered, nextSec)
                        reconciled.forEach { s ->
                            if (s.id.isNotBlank()) {
                                repository.updateSceneFields(
                                    projectId,
                                    s.id,
                                    mapOf(
                                        "durationSec" to s.durationSec,
                                        "trimEndMs" to s.durationSec * 1000L
                                    )
                                )
                            }
                        }
                        actionNote = "Target duration -> ${nextSec}s"
                    }
                }

                repository.addChatMessage(
                    projectId,
                    DirectorMessage(
                        role = "director",
                        text = action.replyText,
                        actionSummary = actionNote
                    )
                )
                repository.incrementDailyAiCalls()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat director failed", e)
                _statusBanner.value = e.localizedMessage ?: "Director chat error"
            } finally {
                _chatBusy.value = false
            }
        }
    }

    fun startProduction() {
        val projectId = _selectedProjectId.value ?: return
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return
        productionManager.startOrResumeProduction(
            scope = viewModelScope,
            project = project,
            characters = characters.value,
            scenes = scenes.value,
            dialect = _selectedDialect.value,
            activeEngineId = activeEngineId.value
        )
    }

    fun pauseProduction() {
        productionManager.pause()
    }

    fun regenerateSingleScene(scene: MovieScene) {
        val projectId = _selectedProjectId.value ?: return
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return
        viewModelScope.launch {
            val fresh = scene.copy(keyframePath = null, videoClipPath = null)
            val res = productionManager.renderSingleSceneWithRetry(
                project = project,
                scene = fresh,
                characters = characters.value,
                dialect = _selectedDialect.value,
                engineId = activeEngineId.value
            )
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Regeneration failed"
            }
        }
    }

    fun generateCharacterPortrait(character: CharacterProfile) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            _portraitBusyCharId.value = character.id
            val res = characterEngine.generateCharacterPortrait(projectId, character)
            res.onSuccess { path ->
                repository.updateCharacterFields(projectId, character.id, mapOf("portraitPath" to path))
                repository.incrementDailyAiCalls()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Portrait generation failed"
            }
            _portraitBusyCharId.value = null
        }
    }

    fun attachCharacterReferencePhoto(character: CharacterProfile, uri: Uri) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stream = appContext.contentResolver.openInputStream(uri) ?: return@launch
                val bitmap = BitmapFactory.decodeStream(stream)
                stream.close()
                if (bitmap != null) {
                    val dir = File(appContext.filesDir, "studio_media/$projectId").apply { mkdirs() }
                    val file = File(dir, "char_ref_${character.id}.jpg")
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    repository.updateCharacterFields(projectId, character.id, mapOf("portraitPath" to file.absolutePath))
                }
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Failed to load reference image"
            }
        }
    }

    fun updateCharacterOutfitAndVoice(
        character: CharacterProfile,
        outfit: String,
        pitch: Double,
        rate: Double
    ) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.updateCharacterFields(
                projectId,
                character.id,
                mapOf(
                    "outfit" to outfit.take(500),
                    "voicePitch" to pitch.coerceIn(0.5, 2.0),
                    "voiceRate" to rate.coerceIn(0.5, 2.0)
                )
            )
        }
    }

    fun synthesizeSceneVoice(scene: MovieScene) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            val leadChar = characters.value.firstOrNull { scene.characterIds.contains(it.id) }
            val res = voiceStudio.synthesizeSceneVoice(projectId, scene, leadChar, _selectedDialect.value)
            res.onSuccess { audioPath ->
                repository.updateSceneFields(projectId, scene.id, mapOf("audioClipPath" to audioPath))
                _statusBanner.value = if (language.value == StudioLanguage.AR) {
                    "تم توليد الصوت للمشهد ${scene.orderIndex + 1}"
                } else {
                    "Voice synthesized for Scene ${scene.orderIndex + 1}"
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Voice synthesis failed"
            }
        }
    }

    fun updateSceneEdits(
        scene: MovieScene,
        title: String,
        subtitleText: String,
        trimStartMs: Long,
        trimEndMs: Long,
        transition: TransitionType
    ) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.updateSceneFields(
                projectId,
                scene.id,
                mapOf(
                    "title" to title.ifBlank { scene.title }.take(150),
                    "subtitleText" to subtitleText.take(1000),
                    "trimStartMs" to trimStartMs.coerceAtLeast(0L),
                    "trimEndMs" to trimEndMs.coerceAtLeast(trimStartMs + 1000L),
                    "transitionType" to transition.name
                )
            )
        }
    }

    fun moveSceneOrder(scene: MovieScene, delta: Int) {
        val projectId = _selectedProjectId.value ?: return
        val ordered = scenes.value.sortedBy { it.orderIndex }.toMutableList()
        val idx = ordered.indexOfFirst { it.id == scene.id }
        val targetIdx = idx + delta
        if (idx < 0 || targetIdx !in ordered.indices) return
        val other = ordered[targetIdx]
        viewModelScope.launch {
            repository.updateSceneFields(projectId, scene.id, mapOf("orderIndex" to other.orderIndex))
            repository.updateSceneFields(projectId, other.id, mapOf("orderIndex" to scene.orderIndex))
        }
    }

    fun deleteScene(scene: MovieScene) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repository.deleteScene(projectId, scene.id)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_selectedProjectId.value == projectId) {
                _selectedProjectId.value = null
            }
        }
    }

    fun runQcAudit(): QcReport? {
        val projectId = _selectedProjectId.value ?: return null
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return null
        val report = qcEngine.auditProject(project, scenes.value)
        _qcReport.value = report
        // Keep Firestore actualDurationSec synchronized with verified reality
        viewModelScope.launch {
            repository.updateProjectFields(
                projectId,
                mapOf("actualDurationSec" to report.actualDurationSec.toLong())
            )
        }
        return report
    }

    fun exportFinalMovie(config: ExportConfig, bypassQcWarning: Boolean = false) {
        val projectId = _selectedProjectId.value ?: return
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return
        val report = runQcAudit() ?: return
        if (!report.isReadyForFinalExport && !bypassQcWarning) {
            _statusBanner.value = if (language.value == StudioLanguage.AR) {
                "فشل فحص الجودة: راجع المشاهد غير المكتملة أو اختر التصدير كمسودة."
            } else {
                "QC Blocked: Fix incomplete scenes or choose Draft Export."
            }
            return
        }

        viewModelScope.launch {
            _exportState.value = ExportUiState.Exporting(5)
            val scoreFile = File(appContext.filesDir, "studio_media/$projectId/cinema_score_bed.wav")
            val scorePath = if (scoreFile.exists()) scoreFile.absolutePath else {
                voiceStudio.generateCinemaScoreTrack(projectId, project.musicMood, 14).getOrNull()
            }

            val result = exportEngine.exportMovie(
                project = project,
                scenes = scenes.value,
                scoreTrackPath = scorePath,
                config = config
            ) { pct ->
                _exportState.value = ExportUiState.Exporting(pct)
            }

            result.onSuccess { outcome ->
                repository.updateProjectFields(projectId, mapOf("status" to ProjectStatus.EXPORTED.name))
                _exportState.value = ExportUiState.Success(outcome)
            }.onFailure { err ->
                _exportState.value = ExportUiState.Error(err.localizedMessage ?: "Export failed")
            }
        }
    }

    fun exportBackupJson(): String? {
        val projectId = _selectedProjectId.value ?: return null
        val project = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId } ?: return null
        return repository.exportProjectBackupJson(project, characters.value, scenes.value)
    }

    fun activeProject(): MovieProject? {
        val pid = _selectedProjectId.value ?: return null
        return (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == pid }
    }
}

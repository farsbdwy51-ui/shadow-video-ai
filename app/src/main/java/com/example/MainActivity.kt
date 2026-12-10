package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.i18n.StudioLanguage
import com.example.i18n.stringsFor
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CharactersScreen
import com.example.ui.screens.CinemaStatusBadge
import com.example.ui.screens.DirectorAndNewMovieScreen
import com.example.ui.screens.EnginesScreen
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.ProjectsAndQueueScreen
import com.example.ui.screens.ScenesScreen
import com.example.ui.screens.StudioTab
import com.example.ui.screens.VideoEditorScreen
import com.example.ui.screens.signOutStudio
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.CinemaBrushes
import com.example.ui.theme.CinemaGlass
import com.example.ui.theme.CinemaObsidian
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ShadowVideoTheme
import com.example.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            val widthSizeClass = calculateWindowSizeClass(this).widthSizeClass
            ShadowVideoTheme {
                AppNavigation(widthSizeClass = widthSizeClass)
            }
        }
    }
}

private fun authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val auth = Firebase.auth
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    auth.addAuthStateListener(listener)
    trySend(auth.currentUser)
    awaitClose { auth.removeAuthStateListener(listener) }
}

@Composable
fun AppNavigation(widthSizeClass: WindowWidthSizeClass) {
    val currentUser by authStateFlow().collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)
    var guestLanguage by rememberSaveable { mutableStateOf(StudioLanguage.AR) }

    if (currentUser == null) {
        CompositionLocalProvider(LocalLayoutDirection provides guestLanguage.layoutDirection) {
            AuthScreen(
                language = guestLanguage,
                onToggleLanguage = {
                    guestLanguage = if (guestLanguage == StudioLanguage.AR) StudioLanguage.EN else StudioLanguage.AR
                },
                onAuthSuccess = {}
            )
        }
        return
    }

    val user = currentUser!!
    key(user.uid) {
        val context = LocalContext.current
        val databaseId = remember(context) { context.getString(R.string.firestore_database_id) }
        val viewModel: StudioViewModel = viewModel(
            key = user.uid,
            factory = StudioViewModel.provideFactory(
                context = context,
                databaseId = databaseId,
                currentUserId = user.uid,
                displayName = user.displayName ?: user.email ?: "Director"
            )
        )
        ShadowStudioShell(
            widthSizeClass = widthSizeClass,
            viewModel = viewModel
        )
    }
}

@Composable
private fun ShadowStudioShell(
    widthSizeClass: WindowWidthSizeClass,
    viewModel: StudioViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val language by viewModel.language.collectAsStateWithLifecycle()
    val strings = stringsFor(language)

    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val characters by viewModel.characters.collectAsStateWithLifecycle()
    val scenes by viewModel.scenes.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val productionJobs by viewModel.productionJobs.collectAsStateWithLifecycle()
    val queueState by viewModel.queueState.collectAsStateWithLifecycle()
    val planningState by viewModel.planningState.collectAsStateWithLifecycle()
    val chatBusy by viewModel.chatBusy.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val engineInfos by viewModel.engineInfos.collectAsStateWithLifecycle()
    val activeEngineId by viewModel.activeEngineId.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val selectedDialect by viewModel.selectedDialect.collectAsStateWithLifecycle()
    val qcReport by viewModel.qcReport.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val portraitBusyCharId by viewModel.portraitBusyCharId.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(StudioTab.DIRECTOR_NEW) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    BackHandler(enabled = currentTab != StudioTab.DIRECTOR_NEW) {
        currentTab = StudioTab.DIRECTOR_NEW
    }

    val activeProject = viewModel.activeProject()
    val useRail = widthSizeClass != WindowWidthSizeClass.Compact

    CompositionLocalProvider(LocalLayoutDirection provides language.layoutDirection) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaObsidian),
            containerColor = CinemaObsidian,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Surface(
                    color = CinemaGlass,
                    border = CinemaBrushes.GlassCardBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CinemaBrushes.VioletBlueGlow),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.MovieCreation,
                                    contentDescription = strings.appTitle,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.appTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (activeProject != null) {
                                    Text(
                                        text = activeProject.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CinemaBlue,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = viewModel::toggleLanguage,
                                modifier = Modifier.testTag("shell_language_toggle")
                            ) {
                                Icon(
                                    Icons.Default.Language,
                                    contentDescription = strings.switchLanguage,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(strings.switchLanguage, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = {
                                    signOutStudio(credentialManager, scope)
                                },
                                modifier = Modifier.testTag("sign_out_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = strings.signOut
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    Surface(
                        color = CinemaGlass,
                        border = CinemaBrushes.GlassCardBorder,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StudioTab.entries.forEach { tab ->
                                val selected = tab == currentTab
                                Surface(
                                    color = if (selected) ElectricViolet.copy(alpha = 0.25f) else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp),
                                    border = if (selected) CinemaBrushes.GlassCardBorder else null,
                                    modifier = Modifier
                                        .widthIn(min = 68.dp)
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { currentTab = tab }
                                        .testTag(tab.tag)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label(strings),
                                            tint = if (selected) ElectricViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = tab.label(strings),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBrushes.ObsidianBackdrop)
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = CinemaGlass,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(8.dp))
                        StudioTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label(strings)) },
                                label = {
                                    Text(
                                        text = tab.label(strings),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Crossfade(targetState = currentTab, label = "studio_tab_crossfade") { tab ->
                        when (tab) {
                            StudioTab.DIRECTOR_NEW -> DirectorAndNewMovieScreen(
                                language = language,
                                strings = strings,
                                activeProject = activeProject,
                                scenes = scenes,
                                chatMessages = chatMessages,
                                planningState = planningState,
                                queueState = queueState,
                                chatBusy = chatBusy,
                                onCreateMoviePlan = viewModel::createAndPlanMovie,
                                onSendChatCommand = viewModel::sendDirectorChat,
                                onStartProduction = viewModel::startProduction,
                                onPauseProduction = viewModel::pauseProduction
                            )
                            StudioTab.PROJECTS -> ProjectsAndQueueScreen(
                                strings = strings,
                                projectsState = projectsState,
                                selectedProjectId = selectedProjectId,
                                jobs = productionJobs,
                                queueState = queueState,
                                onSelectProject = { pid ->
                                    viewModel.selectProject(pid)
                                },
                                onDeleteProject = viewModel::deleteProject,
                                onStartOrResume = viewModel::startProduction,
                                onPause = viewModel::pauseProduction,
                                onCreateBackupJson = viewModel::exportBackupJson
                            )
                            StudioTab.CHARACTERS -> CharactersScreen(
                                strings = strings,
                                characters = characters,
                                busyCharId = portraitBusyCharId,
                                onGeneratePortrait = viewModel::generateCharacterPortrait,
                                onAttachReferencePhoto = viewModel::attachCharacterReferencePhoto,
                                onUpdateCharacter = viewModel::updateCharacterOutfitAndVoice
                            )
                            StudioTab.SCENES -> ScenesScreen(
                                strings = strings,
                                scenes = scenes,
                                onRegenerateScene = viewModel::regenerateSingleScene
                            )
                            StudioTab.EDITOR -> VideoEditorScreen(
                                language = language,
                                strings = strings,
                                activeProject = activeProject,
                                scenes = scenes,
                                selectedDialect = selectedDialect,
                                onSelectDialect = viewModel::setVoiceDialect,
                                onSynthesizeVoice = viewModel::synthesizeSceneVoice,
                                onUpdateSceneEdits = viewModel::updateSceneEdits,
                                onMoveScene = viewModel::moveSceneOrder,
                                onDeleteScene = viewModel::deleteScene,
                                onRegenerateScene = viewModel::regenerateSingleScene
                            )
                            StudioTab.ENGINES -> EnginesScreen(
                                engines = engineInfos,
                                language = language,
                                activeEngineId = activeEngineId,
                                userProfile = userProfile,
                                onSelectEngine = viewModel::setActiveEngine,
                                onRefreshEngines = viewModel::refreshEngines,
                                onSaveApiKey = viewModel::saveEngineApiKey,
                                onAddCustomEngine = viewModel::addCustomEngine,
                                onRemoveCustomEngine = viewModel::removeCustomEngine
                            )
                            StudioTab.EXPORT -> ExportScreen(
                                language = language,
                                project = activeProject,
                                scenes = scenes,
                                qcReport = qcReport,
                                exportState = exportState,
                                onRunQcAudit = { viewModel.runQcAudit() },
                                onStartExport = { cfg, override ->
                                    viewModel.exportFinalMovie(cfg, override)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.ProductionManager
import com.example.engine.ProductionQueueState
import com.example.i18n.StudioLanguage
import com.example.i18n.StudioStrings
import com.example.model.AspectRatioOption
import com.example.model.DirectorMessage
import com.example.model.MovieDurationTarget
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.CinemaBrushes
import com.example.ui.theme.CinemaSurfaceElevated
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldReady
import com.example.viewmodel.PlanningUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DirectorAndNewMovieScreen(
    language: StudioLanguage,
    strings: StudioStrings,
    activeProject: MovieProject?,
    scenes: List<MovieScene>,
    chatMessages: List<DirectorMessage>,
    planningState: PlanningUiState,
    queueState: ProductionQueueState,
    chatBusy: Boolean,
    onCreateMoviePlan: (String, MovieDurationTarget, AspectRatioOption) -> Unit,
    onSendChatCommand: (String) -> Unit,
    onStartProduction: () -> Unit,
    onPauseProduction: () -> Unit
) {
    var moviePrompt by remember { mutableStateOf("") }
    var selectedDuration by remember { mutableStateOf(MovieDurationTarget.THREE_MIN) }
    var selectedAspect by remember { mutableStateOf(AspectRatioOption.LANDSCAPE_16_9) }
    var chatInput by remember { mutableStateOf("") }

    val quickCommands = if (language == StudioLanguage.AR) {
        listOf(
            "اجعل المشهد الأول أكثر واقعية",
            "غيّر ملابس الشخصية الرئيسية",
            "أضف مشهد مطاردة",
            "اجعل الموسيقى أكثر حماساً",
            "أعد إنشاء المشهد الخامس فقط",
            "اجعل مدة الفيلم 10 دقائق"
        )
    } else {
        listOf(
            "Make Scene 1 more cinematic",
            "Change the lead hero's outfit",
            "Add a dramatic chase scene",
            "Make the music more epic",
            "Regenerate Scene 5 only",
            "Set movie duration to 10 minutes"
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_cinema_studio_hero),
                    contentDescription = stringResource(R.string.hero_banner_desc),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.62f)
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(CinemaBrushes.ObsidianBackdrop.let {
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(
                                    androidx.compose.ui.graphics.Color.Transparent,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                                )
                            )
                        })
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    CinemaStatusBadge(text = "V99 AI DIRECTOR", color = CinemaBlue)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = strings.createMovieTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // New Movie Generator Card
        item {
            GlassCinemaCard {
                OutlinedTextField(
                    value = moviePrompt,
                    onValueChange = { moviePrompt = it },
                    placeholder = { Text(strings.promptHint) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_movie_prompt_input")
                )

                Text(
                    text = strings.targetDurationLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MovieDurationTarget.entries.forEach { target ->
                        FilterChip(
                            selected = selectedDuration == target,
                            onClick = { selectedDuration = target },
                            label = {
                                Text(if (language == StudioLanguage.AR) target.labelAr else target.labelEn)
                            },
                            modifier = Modifier.testTag("duration_chip_${target.seconds}")
                        )
                    }
                }

                Text(
                    text = strings.aspectRatioLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AspectRatioOption.entries.forEach { ratio ->
                        FilterChip(
                            selected = selectedAspect == ratio,
                            onClick = { selectedAspect = ratio },
                            label = { Text(ratio.wire) },
                            modifier = Modifier.testTag("aspect_chip_${ratio.wire}")
                        )
                    }
                }

                when (planningState) {
                    is PlanningUiState.Streaming -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "AI Director writing script & scene bible (${planningState.charsGenerated} chars)...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = CinemaBlue
                            )
                        }
                    }
                    is PlanningUiState.Error -> {
                        Text(
                            text = planningState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    PlanningUiState.Idle -> Unit
                }

                NeonActionButton(
                    text = strings.generateMoviePlan,
                    icon = Icons.Default.AutoAwesome,
                    enabled = moviePrompt.isNotBlank() && planningState !is PlanningUiState.Streaming,
                    onClick = { onCreateMoviePlan(moviePrompt, selectedDuration, selectedAspect) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_movie_plan_button")
                )
            }
        }

        // Active Project Production Control & Duration Verification
        if (activeProject != null) {
            item {
                val verifiedSec = ProductionManager.computeVerifiedActualDurationSec(scenes).toInt()
                DurationVerificationBar(
                    actualSec = verifiedSec,
                    targetSec = activeProject.targetDurationSec.toInt(),
                    label = "${activeProject.title} • ${strings.actualVsTarget}",
                    warningText = strings.durationMismatchWarning
                )
            }

            item {
                GlassCinemaCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeProject.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${scenes.size} scenes • ${activeProject.musicMood}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CinemaStatusBadge(
                            text = activeProject.status,
                            color = statusColor(activeProject.status)
                        )
                    }

                    if (activeProject.storyline.isNotBlank()) {
                        Text(
                            text = activeProject.storyline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (queueState.isRunning) {
                        Text(
                            text = queueState.statusMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = CinemaBlue
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (queueState.isRunning) {
                            NeonActionButton(
                                text = strings.pauseQueue,
                                icon = Icons.Default.Pause,
                                onClick = onPauseProduction,
                                containerColor = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pause_production_button")
                            )
                        } else {
                            NeonActionButton(
                                text = strings.startFullProduction,
                                icon = Icons.Default.PlayArrow,
                                enabled = scenes.isNotEmpty(),
                                onClick = onStartProduction,
                                containerColor = EmeraldReady,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("start_production_button")
                            )
                        }
                    }
                }
            }

            // AI Chat Control Header & Quick Chips
            item {
                GlassCinemaCard {
                    Text(
                        text = strings.navDirectorChat,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        quickCommands.forEach { cmd ->
                            AssistChip(
                                onClick = { chatInput = cmd },
                                label = { Text(cmd, style = MaterialTheme.typography.bodyMedium) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = chatInput,
                            onValueChange = { chatInput = it },
                            placeholder = { Text(strings.chatPlaceholder) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("director_chat_input")
                        )
                        IconButton(
                            onClick = {
                                if (chatInput.isNotBlank()) {
                                    onSendChatCommand(chatInput)
                                    chatInput = ""
                                }
                            },
                            enabled = !chatBusy && chatInput.isNotBlank(),
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(ElectricViolet)
                                .testTag("director_chat_send_button")
                        ) {
                            if (chatBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = strings.sendCommand,
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            }

            // Chat History Bubbles
            items(chatMessages, key = { it.id.ifBlank { it.hashCode().toString() } }) { msg ->
                val isDirector = msg.role == "director"
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isDirector) CinemaSurfaceElevated else ElectricViolet.copy(alpha = 0.22f),
                    border = CinemaBrushes.GlassCardBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isDirector) "AI Director" else "Creator",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isDirector) CinemaBlue else ElectricViolet
                            )
                            if (!msg.actionSummary.isNullOrBlank()) {
                                CinemaStatusBadge(text = msg.actionSummary, color = EmeraldReady)
                            }
                        }
                        Text(text = msg.text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

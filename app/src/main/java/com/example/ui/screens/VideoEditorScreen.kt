package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.VoiceDialect
import com.example.i18n.StudioLanguage
import com.example.i18n.StudioStrings
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.TransitionType
import com.example.ui.theme.AmberSlate
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.CinemaBrushes
import com.example.ui.theme.CinemaSurfaceElevated
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldReady
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoEditorScreen(
    language: StudioLanguage,
    strings: StudioStrings,
    activeProject: MovieProject?,
    scenes: List<MovieScene>,
    selectedDialect: VoiceDialect,
    onSelectDialect: (VoiceDialect) -> Unit,
    onSynthesizeVoice: (MovieScene) -> Unit,
    onUpdateSceneEdits: (MovieScene, String, String, Long, Long, TransitionType) -> Unit,
    onMoveScene: (MovieScene, Int) -> Unit,
    onDeleteScene: (MovieScene) -> Unit,
    onRegenerateScene: (MovieScene) -> Unit
) {
    val ordered = remember(scenes) { scenes.sortedBy { it.orderIndex } }
    var selectedSceneId by remember(ordered) { mutableStateOf(ordered.firstOrNull()?.id) }
    val selectedScene = ordered.firstOrNull { it.id == selectedSceneId } ?: ordered.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = strings.editorTitle,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (activeProject == null || ordered.isEmpty()) {
            item {
                GlassCinemaCard {
                    Text(
                        text = strings.noProjectSelected,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@LazyColumn
        }

        // 1. Live Preview Player
        item {
            val clipPaths = ordered.mapNotNull { it.videoClipPath }
            GlassCinemaCard {
                Text(
                    text = strings.previewMovie,
                    style = MaterialTheme.typography.titleMedium,
                    color = CinemaBlue
                )
                CinemaExoPlayerPreview(
                    clipPaths = clipPaths,
                    activeSubtitle = selectedScene?.subtitleText.orEmpty(),
                    modifier = Modifier.testTag("editor_video_preview")
                )
            }
        }

        // 2. Multi-Track Timeline (Video, Voice, Music, Subtitles)
        item {
            GlassCinemaCard {
                Text(
                    text = strings.videoTrack,
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricViolet
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ordered, key = { it.id }) { scene ->
                        val isSel = scene.id == selectedScene?.id
                        val widthDp = ((scene.effectiveDurationMs / 1000L).coerceIn(5L, 40L) * 8 + 72).toInt().dp
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) ElectricViolet.copy(alpha = 0.30f) else CinemaSurfaceElevated,
                            border = if (isSel) CinemaBrushes.GlassCardBorder else null,
                            modifier = Modifier
                                .width(widthDp)
                                .height(64.dp)
                                .clickable { selectedSceneId = scene.id }
                                .testTag("timeline_clip_${scene.orderIndex}")
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "#${scene.orderIndex + 1} ${scene.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${scene.effectiveDurationMs / 1000}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CinemaBlue
                                    )
                                    Text(
                                        text = scene.transitionType,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AmberSlate
                                    )
                                }
                            }
                        }
                    }
                }

                // Voice Track row
                Text(
                    text = strings.voiceTrack,
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldReady
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ordered, key = { "v_${it.id}" }) { scene ->
                        val hasAudio = !scene.audioClipPath.isNullOrBlank() && File(scene.audioClipPath).exists()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (hasAudio) EmeraldReady.copy(alpha = 0.2f) else CinemaSurfaceElevated,
                            modifier = Modifier.height(36.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = if (hasAudio) EmeraldReady else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "#${scene.orderIndex + 1}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                // Music Track indicator
                Text(
                    text = strings.musicTrack,
                    style = MaterialTheme.typography.labelMedium,
                    color = CinemaBlue
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CinemaBlue.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(modifier = Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = CinemaBlue, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = activeProject.musicMood.ifBlank { "Cinematic Score Bed" },
                            style = MaterialTheme.typography.labelMedium,
                            color = CinemaBlue
                        )
                    }
                }

                // Subtitle Track indicator
                Text(
                    text = strings.subtitleTrack,
                    style = MaterialTheme.typography.labelMedium,
                    color = AmberSlate
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AmberSlate.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(modifier = Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Subtitles, contentDescription = null, tint = AmberSlate, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = selectedScene?.subtitleText?.ifBlank { "—" } ?: "—",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmberSlate,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 3. Selected Scene Inspector (Trim, Transition, Reorder, Subtitle, Voice Studio)
        if (selectedScene != null) {
            item(key = "inspector_${selectedScene.id}") {
                var editTitle by remember(selectedScene.id) { mutableStateOf(selectedScene.title) }
                var editSubtitle by remember(selectedScene.id) { mutableStateOf(selectedScene.subtitleText) }
                var editTransition by remember(selectedScene.id) { mutableStateOf(selectedScene.transitionEnum) }
                val maxMs = (selectedScene.durationSec * 1000f).coerceAtLeast(2000f)
                var trimRange by remember(selectedScene.id) {
                    mutableStateOf(
                        selectedScene.trimStartMs.toFloat().coerceIn(0f, maxMs - 1000f)..
                            selectedScene.trimEndMs.toFloat().coerceIn(1000f, maxMs)
                    )
                }

                GlassCinemaCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Scene #${selectedScene.orderIndex + 1} Inspector",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row {
                            IconButton(onClick = { onMoveScene(selectedScene, -1) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move Earlier")
                            }
                            IconButton(onClick = { onMoveScene(selectedScene, 1) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move Later")
                            }
                            IconButton(onClick = { onDeleteScene(selectedScene) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Scene", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Scene Title") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = editSubtitle,
                        onValueChange = { editSubtitle = it },
                        label = { Text(strings.subtitleTrack) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Trim: ${(trimRange.start / 1000f).toInt()}s – ${(trimRange.endInclusive / 1000f).toInt()}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = CinemaBlue
                    )
                    RangeSlider(
                        value = trimRange,
                        onValueChange = { trimRange = it },
                        valueRange = 0f..maxMs
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TransitionType.entries.forEach { tr ->
                            FilterChip(
                                selected = editTransition == tr,
                                onClick = { editTransition = tr },
                                label = { Text(if (language == StudioLanguage.AR) tr.labelAr else tr.labelEn) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onUpdateSceneEdits(
                                selectedScene,
                                editTitle,
                                editSubtitle,
                                trimRange.start.toLong(),
                                trimRange.endInclusive.toLong(),
                                editTransition
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_scene_edits_button")
                    ) {
                        Text("Apply Timeline Edits")
                    }

                    // AI Voice Studio Controls
                    Text(
                        text = "AI Voice Studio Dialect",
                        style = MaterialTheme.typography.titleMedium,
                        color = EmeraldReady
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VoiceDialect.entries.forEach { d ->
                            FilterChip(
                                selected = selectedDialect == d,
                                onClick = { onSelectDialect(d) },
                                label = { Text(if (language == StudioLanguage.AR) d.labelAr else d.labelEn) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onSynthesizeVoice(selectedScene) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("synthesize_voice_button")
                        ) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.synthesizeVoices)
                        }
                        OutlinedButton(
                            onClick = { onRegenerateScene(selectedScene) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("editor_regen_scene_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.regenerateScene)
                        }
                    }
                }
            }
        }
    }
}

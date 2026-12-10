package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.example.i18n.StudioStrings
import com.example.model.CharacterProfile
import com.example.model.MovieScene
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.CinemaSurfaceElevated
import com.example.ui.theme.ElectricViolet
import java.io.File

@Composable
fun CharactersScreen(
    strings: StudioStrings,
    characters: List<CharacterProfile>,
    busyCharId: String?,
    onGeneratePortrait: (CharacterProfile) -> Unit,
    onAttachReferencePhoto: (CharacterProfile, Uri) -> Unit,
    onUpdateCharacter: (CharacterProfile, String, Double, Double) -> Unit
) {
    var pendingPickChar by remember { mutableStateOf<CharacterProfile?>(null) }
    var editingChar by remember { mutableStateOf<CharacterProfile?>(null) }

    // Zero-permission Android Photo Picker (Google Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = pendingPickChar
        if (uri != null && target != null) {
            onAttachReferencePhoto(target, uri)
        }
        pendingPickChar = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = strings.characterLibrary,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (characters.isEmpty()) {
            item {
                GlassCinemaCard {
                    Text(
                        text = strings.noProjectSelected,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(characters, key = { it.id }) { char ->
                val isGenerating = busyCharId == char.id
                GlassCinemaCard(modifier = Modifier.testTag("character_card_${char.id}")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CinemaSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            val hasFile = !char.portraitPath.isNullOrBlank() && File(char.portraitPath).exists()
                            if (isGenerating) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                            } else if (hasFile) {
                                Image(
                                    painter = rememberAsyncImagePainter(File(char.portraitPath!!)),
                                    contentDescription = char.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    Icons.Default.Face,
                                    contentDescription = char.name,
                                    tint = CinemaBlue,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = char.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                CinemaStatusBadge(text = char.role, color = ElectricViolet)
                            }
                            Text(
                                text = "${char.ageAppearance} • ${char.hairStyleColor}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = CinemaBlue
                            )
                            Text(
                                text = "Face: ${char.facialFeatures}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Outfit: ${char.outfit}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Voice: ${char.voiceStyle} (pitch ${"%.2f".format(char.voicePitch)}, rate ${"%.2f".format(char.voiceRate)})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onGeneratePortrait(char) },
                            enabled = !isGenerating,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("gen_portrait_${char.id}")
                        ) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.generatePortrait, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                pendingPickChar = char
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_photo_${char.id}")
                        ) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.addReferencePhoto, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { editingChar = char },
                            modifier = Modifier.testTag("edit_char_${char.id}")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Character", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    editingChar?.let { ch ->
        var outfit by remember(ch.id) { mutableStateOf(ch.outfit) }
        var pitch by remember(ch.id) { mutableFloatStateOf(ch.voicePitch.toFloat()) }
        var rate by remember(ch.id) { mutableFloatStateOf(ch.voiceRate.toFloat()) }

        AlertDialog(
            onDismissRequest = { editingChar = null },
            title = { Text(ch.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = outfit,
                        onValueChange = { outfit = it },
                        label = { Text("Outfit / Costume") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Voice Pitch: ${"%.2f".format(pitch)}")
                    Slider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.6f..1.5f)
                    Text("Voice Rate: ${"%.2f".format(rate)}")
                    Slider(value = rate, onValueChange = { rate = it }, valueRange = 0.7f..1.4f)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateCharacter(ch, outfit, pitch.toDouble(), rate.toDouble())
                    editingChar = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingChar = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun ScenesScreen(
    strings: StudioStrings,
    scenes: List<MovieScene>,
    onRegenerateScene: (MovieScene) -> Unit
) {
    val ordered = remember(scenes) { scenes.sortedBy { it.orderIndex } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "${strings.sceneLibrary} (${ordered.size})",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (ordered.isEmpty()) {
            item {
                GlassCinemaCard {
                    Text(
                        text = strings.noProjectSelected,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(ordered, key = { it.id }) { scene ->
                GlassCinemaCard(modifier = Modifier.testTag("scene_card_${scene.orderIndex}")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "#${scene.orderIndex + 1} • ${scene.title}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${scene.durationSec}s • ${scene.cameraMovement} • ${scene.location}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CinemaBlue
                            )
                        }
                        CinemaStatusBadge(text = scene.status, color = statusColor(scene.status))
                    }

                    val hasThumb = !scene.keyframePath.isNullOrBlank() && File(scene.keyframePath).exists()
                    if (hasThumb) {
                        Image(
                            painter = rememberAsyncImagePainter(File(scene.keyframePath!!)),
                            contentDescription = scene.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(CinemaSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Text(
                        text = scene.cinematicPrompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (scene.dialogue.isNotBlank()) {
                        Text(
                            text = "Dialogue: \"${scene.dialogue}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!scene.errorMessage.isNullOrBlank()) {
                        Text(
                            text = scene.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    OutlinedButton(
                        onClick = { onRegenerateScene(scene) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("regenerate_scene_${scene.orderIndex}")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = strings.regenerateScene, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.regenerateScene)
                    }
                }
            }
        }
    }
}

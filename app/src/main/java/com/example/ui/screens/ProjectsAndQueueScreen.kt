package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.ProductionQueueState
import com.example.i18n.StudioStrings
import com.example.model.MovieProject
import com.example.model.ProductionJob
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldReady
import com.example.viewmodel.UiState

@Composable
fun ProjectsAndQueueScreen(
    strings: StudioStrings,
    projectsState: UiState<List<MovieProject>>,
    selectedProjectId: String?,
    jobs: List<ProductionJob>,
    queueState: ProductionQueueState,
    onSelectProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    onCreateBackupJson: () -> String?
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = strings.navMyProjects,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
        }

        when (projectsState) {
            is UiState.Loading -> {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item {
                    GlassCinemaCard {
                        Text(
                            text = projectsState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
            is UiState.Success -> {
                val list = projectsState.data
                if (list.isEmpty()) {
                    item {
                        GlassCinemaCard {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_stage),
                                contentDescription = stringResource(R.string.empty_stage_desc),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                            Text(
                                text = strings.noProjectSelected,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = strings.createFirstMovie,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(list, key = { it.id }) { proj ->
                        val isSelected = proj.id == selectedProjectId
                        GlassCinemaCard(
                            onClick = { onSelectProject(proj.id) },
                            modifier = Modifier.testTag("project_card_${proj.id}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = proj.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) CinemaBlue else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${proj.aspectRatio} • ${formatSeconds(proj.actualDurationSec.toInt())} / ${formatSeconds(proj.targetDurationSec.toInt())}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                CinemaStatusBadge(text = proj.status, color = statusColor(proj.status))
                                IconButton(
                                    onClick = { onDeleteProject(proj.id) },
                                    modifier = Modifier.testTag("delete_project_${proj.id}")
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete Project",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            if (proj.storyline.isNotBlank()) {
                                Text(
                                    text = proj.storyline,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val json = onCreateBackupJson() ?: return@OutlinedButton
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/json"
                                                putExtra(Intent.EXTRA_SUBJECT, "${proj.title} Backup")
                                                putExtra(Intent.EXTRA_TEXT, json)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "Backup Project JSON"))
                                        },
                                        modifier = Modifier.testTag("backup_project_button")
                                    ) {
                                        Icon(Icons.Default.Backup, contentDescription = "Backup", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text("JSON Backup")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Smart Production Manager Section
        item {
            GlassCinemaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.productionQueue,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    CinemaStatusBadge(
                        text = if (queueState.isRunning) "ACTIVE" else "IDLE",
                        color = if (queueState.isRunning) EmeraldReady else CinemaBlue
                    )
                }

                if (queueState.statusMessage.isNotBlank()) {
                    Text(
                        text = queueState.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CinemaBlue
                    )
                }

                if (!queueState.lastError.isNullOrBlank()) {
                    Text(
                        text = queueState.lastError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonActionButton(
                        text = if (queueState.isRunning) strings.pauseQueue else strings.resumeQueue,
                        icon = if (queueState.isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                        onClick = if (queueState.isRunning) onPause else onStartOrResume,
                        containerColor = if (queueState.isRunning) MaterialTheme.colorScheme.secondary else ElectricViolet,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("queue_toggle_button")
                    )
                }
            }
        }

        items(jobs, key = { it.id }) { job ->
            GlassCinemaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${job.taskType} • Scene ${job.sceneId.take(8)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Retries: ${job.retryCount} • ${job.progress}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CinemaStatusBadge(text = job.status, color = statusColor(job.status))
                }
                LinearProgressIndicator(
                    progress = { (job.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
                if (!job.errorLog.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            text = job.errorLog,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

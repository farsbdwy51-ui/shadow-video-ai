package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.i18n.StudioStrings
import com.example.ui.theme.AmberSlate
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.CinemaBrushes
import com.example.ui.theme.CinemaGlass
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldReady
import java.io.File

enum class StudioTab(val tag: String, val icon: ImageVector) {
    DIRECTOR_NEW("tab_director_new", Icons.Default.AutoAwesome),
    PROJECTS("tab_projects", Icons.Default.FolderSpecial),
    CHARACTERS("tab_characters", Icons.Default.People),
    SCENES("tab_scenes", Icons.Default.MovieFilter),
    EDITOR("tab_editor", Icons.Default.ContentCut),
    ENGINES("tab_engines", Icons.Default.Tune),
    EXPORT("tab_export", Icons.Default.FileDownload);

    fun label(strings: StudioStrings): String = when (this) {
        DIRECTOR_NEW -> strings.navDirectorChat
        PROJECTS -> strings.navMyProjects
        CHARACTERS -> strings.navCharacters
        SCENES -> strings.navScenes
        EDITOR -> strings.navEditor
        ENGINES -> strings.navEngines
        EXPORT -> strings.navExport
    }
}

@Composable
fun GlassCinemaCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(20.dp),
        color = CinemaGlass,
        border = CinemaBrushes.GlassCardBorder
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun CinemaStatusBadge(
    text: String,
    color: Color = CinemaBlue
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.16f),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun DurationVerificationBar(
    actualSec: Int,
    targetSec: Int,
    label: String,
    warningText: String
) {
    val ratio = if (targetSec > 0) (actualSec.toFloat() / targetSec.toFloat()).coerceIn(0f, 1f) else 0f
    val met = actualSec >= (targetSec * 0.95).toInt() && targetSec > 0
    val barColor = if (met) EmeraldReady else AmberSlate

    GlassCinemaCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${formatSeconds(actualSec)} / ${formatSeconds(targetSec)}",
                style = MaterialTheme.typography.labelMedium,
                color = barColor,
                fontWeight = FontWeight.Bold
            )
        }
        LinearProgressIndicator(
            progress = { ratio },
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
        )
        if (!met && targetSec > 0) {
            Text(
                text = warningText,
                style = MaterialTheme.typography.bodyMedium,
                color = AmberSlate
            )
        }
    }
}

@Composable
fun NeonActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = ElectricViolet
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = containerColor),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.height(48.dp)
    ) {
        Icon(icon, contentDescription = text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CinemaExoPlayerPreview(
    clipPaths: List<String>,
    activeSubtitle: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val validFiles = remember(clipPaths) {
        clipPaths.filter { it.isNotBlank() && File(it).exists() }
    }
    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    LaunchedEffect(validFiles) {
        if (validFiles.isNotEmpty()) {
            val items = validFiles.map { MediaItem.fromUri(Uri.fromFile(File(it))) }
            exoPlayer.setMediaItems(items)
            exoPlayer.prepare()
        } else {
            exoPlayer.clearMediaItems()
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
    ) {
        if (validFiles.isEmpty()) {
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Chat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "No rendered MP4 clips yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                    }
                },
                modifier = Modifier.matchParentSize()
            )
        }

        if (activeSubtitle.isNotBlank()) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = activeSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

fun formatSeconds(sec: Int): String {
    val m = sec / 60
    val s = sec % 60
    return "%02d:%02d".format(m, s)
}

fun statusColor(raw: String): Color = when (raw.uppercase()) {
    "COMPLETED", "ONLINE", "READY", "EXPORTED", "PASS" -> EmeraldReady
    "GENERATING", "RUNNING", "PLANNING", "QUEUED" -> CinemaBlue
    "FAILED", "OFFLINE", "ERROR", "BLOCKER" -> CrimsonAlert
    else -> AmberSlate
}

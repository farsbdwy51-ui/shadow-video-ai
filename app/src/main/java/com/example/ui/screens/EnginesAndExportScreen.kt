package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.engine.EngineInfo
import com.example.engine.EngineStatus
import com.example.engine.ExportCodec
import com.example.engine.ExportConfig
import com.example.engine.ExportEngine
import com.example.engine.ExportResolution
import com.example.engine.QcReport
import com.example.engine.QcSeverity
import com.example.i18n.StudioLanguage
import com.example.i18n.stringsFor
import com.example.model.AspectRatioOption
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.UserProfile
import com.example.ui.theme.AmberSlate
import com.example.ui.theme.CinemaBlue
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldReady
import com.example.viewmodel.ExportUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnginesScreen(
    language: StudioLanguage,
    engines: List<EngineInfo>,
    activeEngineId: String,
    userProfile: UserProfile?,
    onSelectEngine: (String) -> Unit,
    onRefreshEngines: () -> Unit,
    onSaveApiKey: (engineId: String, token: String) -> Unit,
    onAddCustomEngine: (name: String, url: String, modelId: String, type: String) -> Unit,
    onRemoveCustomEngine: (String) -> Unit
) {
    val strings = stringsFor(language)
    val isAr = language == StudioLanguage.AR

    var keyDialogEngine by remember { mutableStateOf<EngineInfo?>(null) }
    var keyInput by remember { mutableStateOf("") }

    var showAddDialog by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("") }
    var customType by remember { mutableStateOf("CUSTOM_REST") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.engineSettingsTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.offlineEngineNotice,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefreshEngines,
                    modifier = Modifier.testTag("refresh_engines_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh engines")
                }
            }
        }

        // Free AI & Resource Quota Monitor Card
        item {
            GlassCinemaCard(modifier = Modifier.testTag("quota_monitor_card")) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Memory, contentDescription = null, tint = CinemaBlue)
                    Text(
                        text = strings.quotaMonitorTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                val callsCount = userProfile?.dailyAiCalls ?: 0L
                val freeCount = engines.count { it.isFreeTier }
                val onlineCount = engines.count { it.status == EngineStatus.ONLINE }

                Text(
                    text = if (isAr) {
                        "المحركات المجانية: $freeCount | المتصلة حالياً: $onlineCount | طلبات الذكاء الاصطناعي اليومية: $callsCount"
                    } else {
                        "Free-tier engines: $freeCount | Online now: $onlineCount | Session AI calls logged: $callsCount"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = if (isAr) {
                        "الأولوية التلقائية للمحركات المجانية ومحركات المصدر المفتوح والمحلية (ComfyUI / HuggingFace BYOK / Gemini Motion). لا يتم اختلاق أي حالة اتصال وهمية."
                    } else {
                        "Auto-prioritizes zero-cost, open-source, and local endpoints (Gemini Motion, HuggingFace BYOK, Local ComfyUI). External endpoints report real HTTP reachability without simulation."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            OutlinedButton(
                onClick = { showAddDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_custom_engine_button")
            ) {
                Icon(Icons.Default.AddCircleOutline, contentDescription = strings.addCustomEngine, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.addCustomEngine)
            }
        }

        items(engines, key = { it.id }) { engine ->
            val selected = engine.id == activeEngineId
            val badgeColor = when (engine.status) {
                EngineStatus.ONLINE -> EmeraldReady
                EngineStatus.AUTH_REQUIRED -> AmberSlate
                EngineStatus.QUOTA_EXCEEDED, EngineStatus.OFFLINE -> CrimsonAlert
            }
            val statusLabel = when (engine.status) {
                EngineStatus.ONLINE -> if (isAr) "متصل • ONLINE" else "ONLINE"
                EngineStatus.OFFLINE -> if (isAr) "غير متصل • OFFLINE" else "OFFLINE"
                EngineStatus.AUTH_REQUIRED -> if (isAr) "يتطلب مفتاح API" else "AUTH REQUIRED"
                EngineStatus.QUOTA_EXCEEDED -> if (isAr) "تجاوز الحصة" else "QUOTA EXCEEDED"
            }

            GlassCinemaCard(
                modifier = Modifier.testTag("engine_card_${engine.id}"),
                onClick = { onSelectEngine(engine.id) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = engine.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${engine.provider} • ${engine.quotaDescription}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CinemaStatusBadge(text = statusLabel, color = badgeColor)
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (engine.isFreeTier) {
                        CinemaStatusBadge(
                            text = if (isAr) "مجاني" else "FREE TIER",
                            color = EmeraldReady
                        )
                    }
                    if (engine.isLocalOrOpenSource) {
                        CinemaStatusBadge(
                            text = if (isAr) "مفتوح المصدر / محلي" else "OPEN / LOCAL",
                            color = CinemaBlue
                        )
                    }
                    engine.capabilities.take(4).forEach { cap ->
                        CinemaStatusBadge(text = cap.name.replace('_', ' '), color = ElectricViolet)
                    }
                }

                Text(
                    text = engine.statusDetail,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectEngine(engine.id) },
                        label = {
                            Text(
                                if (selected) {
                                    if (isAr) "المحرك النشط" else "Active Engine"
                                } else {
                                    if (isAr) "تفعيل" else "Use Engine"
                                }
                            )
                        }
                    )

                    if (engine.id != "gemini_motion") {
                        OutlinedButton(
                            onClick = {
                                keyInput = ""
                                keyDialogEngine = engine
                            },
                            modifier = Modifier.testTag("configure_key_${engine.id}")
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isAr) "مفتاح API" else "API Token")
                        }
                    }

                    if (engine.id.startsWith("custom_")) {
                        IconButton(onClick = { onRemoveCustomEngine(engine.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove engine", tint = CrimsonAlert)
                        }
                    }
                }
            }
        }
    }

    if (keyDialogEngine != null) {
        val target = keyDialogEngine!!
        AlertDialog(
            onDismissRequest = { keyDialogEngine = null },
            title = { Text(if (isAr) "مفتاح الأمان للمحرك: ${target.displayName}" else "API Token: ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isAr) {
                            "يتم تشفير المفتاح محلياً باستخدام Android Keystore AES-256-GCM ولا يُرسل لغير نقطة المحرك."
                        } else {
                            "Encrypted at rest via Android Keystore AES-256-GCM. Never hardcoded or shared."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        label = { Text("Bearer / API Token") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveApiKey(target.id, keyInput)
                        keyDialogEngine = null
                    }
                ) {
                    Text(if (isAr) "حفظ آمن" else "Save Encrypted")
                }
            },
            dismissButton = {
                TextButton(onClick = { keyDialogEngine = null }) {
                    Text(if (isAr) "إلغاء" else "Cancel")
                }
            }
        )
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(strings.addCustomEngine) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text(if (isAr) "اسم المحرك" else "Engine Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text(if (isAr) "رابط Endpoint (HTTP/HTTPS)" else "Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = customModel,
                        onValueChange = { customModel = it },
                        label = { Text(if (isAr) "معرّف النموذج (اختياري)" else "Model ID (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = customType == "CUSTOM_REST",
                            onClick = { customType = "CUSTOM_REST" },
                            label = { Text("ComfyUI / REST") }
                        )
                        FilterChip(
                            selected = customType == "HUGGINGFACE",
                            onClick = { customType = "HUGGINGFACE" },
                            label = { Text("HuggingFace") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (customName.isNotBlank() && customUrl.startsWith("http")) {
                            onAddCustomEngine(customName, customUrl, customModel.ifBlank { "custom-model" }, customType)
                            customName = ""
                            customUrl = ""
                            customModel = ""
                            showAddDialog = false
                        }
                    },
                    enabled = customName.isNotBlank() && customUrl.startsWith("http")
                ) {
                    Text(if (isAr) "إضافة المحرك" else "Register")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(if (isAr) "إلغاء" else "Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(
    language: StudioLanguage,
    project: MovieProject?,
    scenes: List<MovieScene>,
    qcReport: QcReport?,
    exportState: ExportUiState,
    onRunQcAudit: () -> Unit,
    onStartExport: (ExportConfig, bypassQcWarning: Boolean) -> Unit
) {
    val strings = stringsFor(language)
    val context = LocalContext.current
    val isAr = language == StudioLanguage.AR

    if (project == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            GlassCinemaCard {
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
        return
    }

    var selectedCodec by remember { mutableStateOf(ExportCodec.H264) }
    var selectedResolution by remember { mutableStateOf(ExportResolution.RES_720P) }
    var selectedAspect by remember(project.id) { mutableStateOf(project.aspectRatioEnum) }
    var includeScore by remember { mutableStateOf(true) }
    var allowDraftOverride by remember { mutableStateOf(false) }

    val h265Supported = remember { ExportEngine.isCodecSupported(ExportCodec.H265) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 900.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "${strings.exportTitle} — ${project.title}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        // QC Engine Panel
        item {
            GlassCinemaCard(modifier = Modifier.testTag("qc_panel_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = CinemaBlue)
                        Text(
                            text = strings.qcTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(
                        onClick = onRunQcAudit,
                        modifier = Modifier.testTag("run_qc_button")
                    ) {
                        Text(strings.runQcCheck)
                    }
                }

                if (qcReport != null) {
                    val ready = qcReport.isReadyForFinalExport
                    CinemaStatusBadge(
                        text = if (ready) strings.qcPassed else strings.qcBlocked,
                        color = if (ready) EmeraldReady else CrimsonAlert
                    )

                    DurationVerificationBar(
                        actualSec = qcReport.actualDurationSec,
                        targetSec = qcReport.targetDurationSec,
                        label = strings.actualVsTarget,
                        warningText = strings.durationMismatchWarning
                    )

                    qcReport.items.forEach { item ->
                        val itemColor = when (item.severity) {
                            QcSeverity.PASS -> EmeraldReady
                            QcSeverity.WARNING -> AmberSlate
                            QcSeverity.BLOCKER -> CrimsonAlert
                        }
                        val itemIcon = when (item.severity) {
                            QcSeverity.PASS -> Icons.Default.CheckCircle
                            QcSeverity.WARNING -> Icons.Default.WarningAmber
                            QcSeverity.BLOCKER -> Icons.Default.ErrorOutline
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(itemIcon, contentDescription = item.severity.name, tint = itemColor, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isAr) item.titleAr else item.titleEn,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = itemColor,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isAr) item.detailAr else item.detailEn,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (!ready) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.exportAnywayWarning,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AmberSlate,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = allowDraftOverride,
                                onCheckedChange = { allowDraftOverride = it },
                                modifier = Modifier.testTag("draft_override_switch")
                            )
                        }
                    }
                } else {
                    Text(
                        text = if (isAr) {
                            "اضغط «${strings.runQcCheck}» للتحقق من سلامة المشاهد والمدة الفعلية والصوت قبل تصدير MP4."
                        } else {
                            "Run pre-export QC audit to verify scene integrity, duration accuracy, audio tracks, and subtitles."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Export Settings Card
        item {
            GlassCinemaCard {
                Text(
                    text = "${strings.codecLabel} & ${strings.resolutionLabel}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedCodec == ExportCodec.H264,
                        onClick = { selectedCodec = ExportCodec.H264 },
                        label = { Text(ExportCodec.H264.label) }
                    )
                    FilterChip(
                        selected = selectedCodec == ExportCodec.H265,
                        onClick = { if (h265Supported) selectedCodec = ExportCodec.H265 },
                        enabled = h265Supported,
                        label = {
                            Text(
                                if (h265Supported) ExportCodec.H265.label
                                else "${ExportCodec.H265.label} (N/A)"
                            )
                        }
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExportResolution.entries.forEach { res ->
                        FilterChip(
                            selected = selectedResolution == res,
                            onClick = { selectedResolution = res },
                            label = { Text(res.label) },
                            modifier = Modifier.testTag("export_res_${res.name}")
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AspectRatioOption.entries.forEach { aspect ->
                        FilterChip(
                            selected = selectedAspect == aspect,
                            onClick = { selectedAspect = aspect },
                            label = { Text(aspect.wire) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.musicTrack, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = includeScore, onCheckedChange = { includeScore = it })
                }

                val hasRenderableClips = scenes.any { !it.videoClipPath.isNullOrBlank() }
                val canExport = hasRenderableClips &&
                    exportState !is ExportUiState.Exporting &&
                    (qcReport?.isReadyForFinalExport == true || allowDraftOverride || qcReport == null)

                Button(
                    onClick = {
                        onStartExport(
                            ExportConfig(
                                codec = selectedCodec,
                                resolution = selectedResolution,
                                aspectRatio = selectedAspect,
                                includeBackgroundScore = includeScore
                            ),
                            allowDraftOverride
                        )
                    },
                    enabled = canExport,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("export_mp4_button")
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.exportMp4, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Export Progress / Result
        item {
            when (exportState) {
                ExportUiState.Idle -> Unit
                is ExportUiState.Exporting -> {
                    GlassCinemaCard {
                        Text(
                            text = if (isAr) "جارٍ ترميز ودمج MP4... ${exportState.progressPercent}%"
                            else "Encoding & muxing MP4... ${exportState.progressPercent}%",
                            style = MaterialTheme.typography.titleMedium,
                            color = CinemaBlue
                        )
                        LinearProgressIndicator(
                            progress = { exportState.progressPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }
                is ExportUiState.Success -> {
                    val outcome = exportState.outcome
                    val mb = outcome.fileSizeBytes / (1024.0 * 1024.0)
                    GlassCinemaCard(modifier = Modifier.testTag("export_success_card")) {
                        CinemaStatusBadge(
                            text = if (isAr) "تم التصدير بنجاح" else "MP4 EXPORTED",
                            color = EmeraldReady
                        )
                        Text(
                            text = "${outcome.codecLabel} • ${outcome.resolutionLabel}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isAr) {
                                "المدة الفعلية: ${formatSeconds((outcome.durationMs / 1000L).toInt())} | الحجم: ${"%.2f".format(mb)} MB"
                            } else {
                                "Measured Runtime: ${formatSeconds((outcome.durationMs / 1000L).toInt())} | Size: ${"%.2f".format(mb)} MB"
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (!outcome.galleryUri.isNullOrBlank()) {
                            Text(
                                text = if (isAr) "تم الحفظ في معرض الأفلام (Movies/ShadowVideoAI)" else "Saved to Movies/ShadowVideoAI gallery",
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmeraldReady
                            )
                            OutlinedButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, Uri.parse(outcome.galleryUri))
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, project.title))
                                },
                                modifier = Modifier.testTag("share_exported_mp4_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isAr) "مشاركة الفيلم" else "Share Film")
                            }
                        }
                    }
                }
                is ExportUiState.Error -> {
                    GlassCinemaCard {
                        CinemaStatusBadge(text = "EXPORT ERROR", color = CrimsonAlert)
                        Text(
                            text = exportState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CrimsonAlert
                        )
                    }
                }
            }
        }
    }
}

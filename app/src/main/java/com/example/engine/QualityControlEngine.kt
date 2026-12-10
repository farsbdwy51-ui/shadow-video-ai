package com.example.engine

import android.media.MediaMetadataRetriever
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.SceneStatus
import java.io.File

enum class QcSeverity { PASS, WARNING, BLOCKER }

data class QcCheckItem(
    val code: String,
    val titleEn: String,
    val titleAr: String,
    val detailEn: String,
    val detailAr: String,
    val severity: QcSeverity
)

data class QcReport(
    val isReadyForFinalExport: Boolean,
    val actualDurationSec: Int,
    val targetDurationSec: Int,
    val completedSceneCount: Int,
    val totalSceneCount: Int,
    val items: List<QcCheckItem>
) {
    val blockerCount: Int get() = items.count { it.severity == QcSeverity.BLOCKER }
    val warningCount: Int get() = items.count { it.severity == QcSeverity.WARNING }
}

interface MediaFileValidator {
    fun isValidVideoFile(path: String?): Boolean
    fun isValidAudioFile(path: String?): Boolean
}

class AndroidMediaFileValidator : MediaFileValidator {
    override fun isValidVideoFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        if (!file.exists() || file.length() < 1024L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            dur > 0L
        } catch (_: Exception) {
            false
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    override fun isValidAudioFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        return file.exists() && file.length() > 44L
    }
}

class QualityControlEngine(
    private val validator: MediaFileValidator = AndroidMediaFileValidator()
) {
    fun auditProject(project: MovieProject, scenes: List<MovieScene>): QcReport {
        val ordered = scenes.sortedBy { it.orderIndex }
        val items = mutableListOf<QcCheckItem>()

        // 1. Scene presence
        if (ordered.isEmpty()) {
            items.add(
                QcCheckItem(
                    code = "NO_SCENES",
                    titleEn = "No Scenes Found",
                    titleAr = "لا توجد مشاهد",
                    detailEn = "Generate a movie plan before exporting.",
                    detailAr = "قم بتوليد خطة الفيلم والمشاهد قبل التصدير.",
                    severity = QcSeverity.BLOCKER
                )
            )
        } else {
            val missingOrFailed = ordered.filter { it.statusEnum != SceneStatus.COMPLETED }
            if (missingOrFailed.isNotEmpty()) {
                items.add(
                    QcCheckItem(
                        code = "INCOMPLETE_SCENES",
                        titleEn = "Incomplete Scenes (${missingOrFailed.size}/${ordered.size})",
                        titleAr = "مشاهد غير مكتملة (${missingOrFailed.size}/${ordered.size})",
                        detailEn = "Scenes ${missingOrFailed.joinToString { "#${it.orderIndex + 1}" }} are not rendered yet.",
                        detailAr = "المشاهد ${missingOrFailed.joinToString { "#${it.orderIndex + 1}" }} لم يكتمل توليدها بعد.",
                        severity = QcSeverity.BLOCKER
                    )
                )
            } else {
                items.add(
                    QcCheckItem(
                        code = "ALL_SCENES_PRESENT",
                        titleEn = "All Scenes Generated",
                        titleAr = "جميع المشاهد مكتملة",
                        detailEn = "${ordered.size} of ${ordered.size} scenes completed.",
                        detailAr = "اكتمل ${ordered.size} من أصل ${ordered.size} مشهد.",
                        severity = QcSeverity.PASS
                    )
                )
            }
        }

        // 2. Corrupt / missing video file check
        val corruptClips = ordered.filter { it.statusEnum == SceneStatus.COMPLETED && !validator.isValidVideoFile(it.videoClipPath) }
        if (corruptClips.isNotEmpty()) {
            items.add(
                QcCheckItem(
                    code = "CORRUPT_CLIPS",
                    titleEn = "Missing or Corrupt Video Clips",
                    titleAr = "ملفات فيديو تالفة أو مفقودة",
                    detailEn = "Scenes ${corruptClips.joinToString { "#${it.orderIndex + 1}" }} have invalid MP4 clips.",
                    detailAr = "المشاهد ${corruptClips.joinToString { "#${it.orderIndex + 1}" }} تفتقد ملف فيديو سليم.",
                    severity = QcSeverity.BLOCKER
                )
            )
        } else if (ordered.any { it.statusEnum == SceneStatus.COMPLETED }) {
            items.add(
                QcCheckItem(
                    code = "CLIPS_VERIFIED",
                    titleEn = "Video Files Integrity Verified",
                    titleAr = "تم التحقق من سلامة ملفات الفيديو",
                    detailEn = "Every completed clip passed container & duration inspection.",
                    detailAr = "جميع مقاطع الفيديو سليمة وقابلة للدمج.",
                    severity = QcSeverity.PASS
                )
            )
        }

        // 3. Actual vs Target duration check (never claim complete if shorter)
        val completedDurationSec = ordered
            .filter { it.statusEnum == SceneStatus.COMPLETED && validator.isValidVideoFile(it.videoClipPath) }
            .sumOf { (it.effectiveDurationMs / 1000L).toInt() }
        val targetSec = project.targetDurationSec.toInt().coerceAtLeast(1)
        if (completedDurationSec < (targetSec * 0.95).toInt()) {
            items.add(
                QcCheckItem(
                    code = "DURATION_SHORTFALL",
                    titleEn = "Duration Below Target (${completedDurationSec}s / ${targetSec}s)",
                    titleAr = "المدة الفعلية أقل من المطلوب (${completedDurationSec}ث / ${targetSec}ث)",
                    detailEn = "Movie is shorter than requested target duration.",
                    detailAr = "المدة الفعلية للفيلم أقل من المدة المطلوبة.",
                    severity = QcSeverity.BLOCKER
                )
            )
        } else {
            items.add(
                QcCheckItem(
                    code = "DURATION_OK",
                    titleEn = "Duration Target Met (${completedDurationSec}s)",
                    titleAr = "المدة المطلوبة مكتملة (${completedDurationSec}ث)",
                    detailEn = "Matches requested ${targetSec}s runtime.",
                    detailAr = "يطابق المدة المطلوبة ($targetSec ثانية).",
                    severity = QcSeverity.PASS
                )
            )
        }

        // 4. Duplicate scene prompt detection
        val normalizedPrompts = ordered.map { it.cinematicPrompt.trim().lowercase() }
        val duplicateCount = normalizedPrompts.size - normalizedPrompts.distinct().size
        if (duplicateCount > 0) {
            items.add(
                QcCheckItem(
                    code = "DUPLICATE_SCENES",
                    titleEn = "Duplicate Scene Prompts ($duplicateCount)",
                    titleAr = "تشابه أو تكرار في المشاهد ($duplicateCount)",
                    detailEn = "Refine repeated prompts to ensure visual variety.",
                    detailAr = "يُفضل تنويع وصف المشاهد المتكررة لتحسين السرد.",
                    severity = QcSeverity.WARNING
                )
            )
        }

        // 5. Audio track verification
        val missingAudio = ordered.filter {
            (it.narration.isNotBlank() || it.dialogue.isNotBlank()) && !validator.isValidAudioFile(it.audioClipPath)
        }
        if (missingAudio.isNotEmpty()) {
            items.add(
                QcCheckItem(
                    code = "MISSING_VOICE_AUDIO",
                    titleEn = "Missing Voice Tracks (${missingAudio.size})",
                    titleAr = "مسارات صوتية غير مولدة (${missingAudio.size})",
                    detailEn = "Synthesize voiceovers for scenes ${missingAudio.joinToString { "#${it.orderIndex + 1}" }}.",
                    detailAr = "قم بتوليد الصوت للمشاهد ${missingAudio.joinToString { "#${it.orderIndex + 1}" }}.",
                    severity = QcSeverity.WARNING
                )
            )
        } else if (ordered.isNotEmpty()) {
            items.add(
                QcCheckItem(
                    code = "AUDIO_OK",
                    titleEn = "Voice & Audio Sync Ready",
                    titleAr = "الصوت متزامن وجاهز",
                    detailEn = "Spoken scenes have verified audio tracks.",
                    detailAr = "جميع المشاهد الناطقة تمتلك ملفات صوت جاهزة.",
                    severity = QcSeverity.PASS
                )
            )
        }

        // 6. Chronological timeline order
        val indices = ordered.map { it.orderIndex }
        val expected = ordered.indices.map { it.toLong() }
        if (indices != expected && ordered.isNotEmpty()) {
            items.add(
                QcCheckItem(
                    code = "ORDER_GAP",
                    titleEn = "Timeline Index Gap",
                    titleAr = "فجوة في الترتيب الزمني",
                    detailEn = "Scene indices have gaps; reorder before final master.",
                    detailAr = "يوجد فجوة في ترقيم المشاهد على الخط الزمني.",
                    severity = QcSeverity.WARNING
                )
            )
        }

        // 7. Subtitle coverage
        val missingSubs = ordered.count { it.subtitleText.isBlank() && (it.dialogue.isNotBlank() || it.narration.isNotBlank()) }
        if (missingSubs > 0) {
            items.add(
                QcCheckItem(
                    code = "MISSING_SUBTITLES",
                    titleEn = "Missing Subtitles ($missingSubs scenes)",
                    titleAr = "مشاهد بدون ترجمة نصية ($missingSubs)",
                    detailEn = "Some spoken scenes do not have subtitle text.",
                    detailAr = "بعض المشاهد الناطقة لا تحتوي على نص ترجمة.",
                    severity = QcSeverity.WARNING
                )
            )
        }

        val hasBlockers = items.any { it.severity == QcSeverity.BLOCKER }
        return QcReport(
            isReadyForFinalExport = !hasBlockers,
            actualDurationSec = completedDurationSec,
            targetDurationSec = project.targetDurationSec.toInt(),
            completedSceneCount = ordered.count { it.statusEnum == SceneStatus.COMPLETED },
            totalSceneCount = ordered.size,
            items = items
        )
    }
}

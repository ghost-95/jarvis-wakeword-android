package com.jarvis.core.fury

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.UUID

enum class MissionStage { QUEUED, COLLECTING_SOURCES, VERIFYING, WRITING_REPORT, GENERATING_PDF, AWAITING_APPROVAL, SAVED_AND_VERIFIED, FAILED, CANCELLED }

data class MissionState(val id: String = UUID.randomUUID().toString(), val goal: String, val stage: MissionStage = MissionStage.QUEUED, val artifacts: List<String> = emptyList(), val error: String? = null)

class FuryOperator(
    private val outputDir: File,
    private val collectSources: suspend (String) -> List<String>,
    private val verifyClaims: suspend (List<String>) -> List<String>,
    private val writeReport: suspend (String, List<String>) -> String,
    private val renderPdf: suspend (String, File) -> Unit,
    private val requestUserApproval: suspend (String) -> Boolean
) {
    private val _state = MutableStateFlow<MissionState?>(null)
    val state: StateFlow<MissionState?> = _state

    suspend fun runMission(goal: String, requiresSensitiveApproval: Boolean = false): MissionState {
        var current = MissionState(goal = goal); _state.value = current
        return try {
            current = current.copy(stage = MissionStage.COLLECTING_SOURCES).also { _state.value = it }
            val sources = collectSources(goal)
            current = current.copy(stage = MissionStage.VERIFYING).also { _state.value = it }
            val verified = verifyClaims(sources)
            current = current.copy(stage = MissionStage.WRITING_REPORT).also { _state.value = it }
            val report = writeReport(goal, verified)
            if (requiresSensitiveApproval) {
                current = current.copy(stage = MissionStage.AWAITING_APPROVAL).also { _state.value = it }
                if (!requestUserApproval("Save PDF report for: $goal")) {
                    return current.copy(stage = MissionStage.CANCELLED).also { _state.value = it }
                }
            }
            current = current.copy(stage = MissionStage.GENERATING_PDF).also { _state.value = it }
            if (!outputDir.exists()) outputDir.mkdirs()
            val pdfFile = File(outputDir, "mission_${current.id.take(8)}.pdf")
            renderPdf(report, pdfFile)
            check(pdfFile.exists() && pdfFile.length() > 0L) { "PDF verification failed" }
            current.copy(stage = MissionStage.SAVED_AND_VERIFIED, artifacts = listOf(pdfFile.absolutePath)).also { _state.value = it }
        } catch (e: CancellationException) {
            current.copy(stage = MissionStage.CANCELLED).also { _state.value = it }
        } catch (e: Throwable) {
            current.copy(stage = MissionStage.FAILED, error = e.message).also { _state.value = it }
        }
    }
}

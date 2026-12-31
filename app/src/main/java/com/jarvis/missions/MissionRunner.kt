package com.jarvis.missions

import kotlinx.coroutines.*
import java.util.UUID

interface StepExecutor {
    suspend fun execute(step: MissionStep, mission: Mission): String
}

class MissionRunner(
    private val store: MissionStore,
    private val executor: StepExecutor,
    private val approve: suspend (MissionStep) -> Boolean,
    private val scope: CoroutineScope
) {
    private val active = mutableMapOf<String, Job>()

    fun create(goal: String): Mission {
        val steps = listOf(
            MissionStep("r", StepKind.RESEARCH, "Delegate research and collect sources"),
            MissionStep("v", StepKind.VERIFY, "Verify information"),
            MissionStep("w", StepKind.WRITE, "Write the report"),
            MissionStep("p", StepKind.PDF, "Generate the PDF"),
            MissionStep("s", StepKind.SAVE, "Save the file", requiresApproval = true),
            MissionStep("c", StepKind.CHECK, "Check that the file exists"),
            MissionStep("d", StepKind.REPORT, "Report completion")
        )
        val m = Mission(UUID.randomUUID().toString(), goal, steps, createdAt = System.currentTimeMillis())
        store.save(m)
        return m
    }

    fun start(mission: Mission, onUpdate: (Mission) -> Unit = {}) {
        val job = scope.launch {
            var current = mission.copy(state = MissionState.RUNNING, updatedAt = System.currentTimeMillis())
            store.save(current); onUpdate(current)
            try {
                for (step in current.steps) {
                    if (step.requiresApproval) {
                        current = current.copy(state = MissionState.AWAITING_APPROVAL)
                        store.save(current); onUpdate(current)
                        if (!approve(step)) {
                            current = current.copy(state = MissionState.CANCELLED)
                            store.save(current); onUpdate(current); return@launch
                        }
                        current = current.copy(state = MissionState.RUNNING)
                    }
                    val out = executor.execute(step, current)
                    val updated = current.steps.map { if (it.id == step.id) it.copy(done = true, output = out) else it }
                    current = current.copy(steps = updated, updatedAt = System.currentTimeMillis())
                    store.save(current); onUpdate(current)
                }
                current = current.copy(state = MissionState.COMPLETED, result = current.steps.lastOrNull()?.output)
            } catch (c: CancellationException) {
                current = current.copy(state = MissionState.CANCELLED)
                throw c
            } catch (e: Exception) {
                current = current.copy(state = MissionState.FAILED, result = e.message)
            } finally {
                store.save(current); onUpdate(current)
                active.remove(mission.id)
            }
        }
        active[mission.id] = job
    }

    fun cancel(id: String) { active[id]?.cancel() }
    fun recover(): List<Mission> = store.list().filter { it.state == MissionState.RUNNING || it.state == MissionState.AWAITING_APPROVAL }
}

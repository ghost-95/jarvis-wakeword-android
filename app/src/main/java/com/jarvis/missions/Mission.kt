package com.jarvis.missions

import kotlinx.serialization.Serializable

@Serializable enum class MissionState { CREATED, RUNNING, AWAITING_APPROVAL, COMPLETED, FAILED, CANCELLED }
@Serializable enum class StepKind { RESEARCH, VERIFY, WRITE, PDF, SAVE, CHECK, REPORT }

@Serializable
data class MissionStep(
    val id: String, val kind: StepKind, val description: String,
    val requiresApproval: Boolean = false, val done: Boolean = false, val output: String? = null
)

@Serializable
data class Mission(
    val id: String, val goal: String, val steps: List<MissionStep>,
    val state: MissionState = MissionState.CREATED, val createdAt: Long,
    val updatedAt: Long = createdAt, val result: String? = null
)

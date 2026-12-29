package com.jarvis.wakeword

/**
 * FURY — JARVIS mission coordinator foundation.
 *
 * This layer plans and routes work only. It does not execute tools,
 * change files, send messages, spend money, or modify device settings.
 * Execution and approval remain under the existing Missions system.
 */
enum class FuryRisk {
    ROUTINE,
    SENSITIVE
}

data class FurySpecialist(
    val id: String,
    val title: String,
    val purpose: String,
    val capabilities: List<String>
)

data class FuryMissionStep(
    val id: String,
    val specialistId: String,
    val objective: String,
    val risk: FuryRisk,
    val requiresApproval: Boolean
)

data class FuryMissionPlan(
    val goal: String,
    val coordinator: String = "FURY",
    val steps: List<FuryMissionStep>,
    val requiresApproval: Boolean
)

object FuryCoordinator {

    private val registry = listOf(
        FurySpecialist(
            "FRIDAY", "Voice & Communication",
            "Conversation, language, summaries and user communication.",
            listOf("conversation", "translation", "writing", "summaries", "voice")
        ),
        FurySpecialist(
            "XAVIER", "Research & Intelligence",
            "Web research, source checking and information analysis.",
            listOf("research", "search", "fact checking", "analysis", "comparison")
        ),
        FurySpecialist(
            "ROCKET", "Engineering",
            "Software development, coding, debugging and technical projects.",
            listOf("coding", "software", "debugging", "engineering", "testing")
        ),
        FurySpecialist(
            "ULTRON", "Security",
            "Security reviews, permission checks and risk assessment.",
            listOf("security", "privacy", "permissions", "threat analysis", "audit")
        ),
        FurySpecialist(
            "FURY", "Mission Command",
            "Mission planning, task coordination and workflow management.",
            listOf("planning", "orchestration", "automation", "task management")
        ),
        FurySpecialist(
            "VISION", "Knowledge & Memory",
            "Knowledge organization, retrieval and long-term context.",
            listOf("memory", "knowledge", "documents", "personal context")
        ),
        FurySpecialist(
            "STRANGE", "Financial Intelligence",
            "Financial research, market analysis and financial education.",
            listOf("finance", "markets", "budgeting", "financial analysis")
        )
    )

    private val sensitivePatterns = listOf(
        Regex("\\b(delete|erase|remove|wipe|format)\\b"),
        Regex("\\b(send|message|email|call|post|publish|share)\\b"),
        Regex("\\b(pay|purchase|buy|order|transfer|spend|withdraw)\\b"),
        Regex("\\b(install|uninstall|merge|deploy|release)\\b"),
        Regex("\\b(password|credential|security setting|permission change)\\b")
    )

    /** Bridges existing mission roles to the new specialist identities. */
    fun specialistForLegacyAgent(agent: String): FurySpecialist? {
        val id = when (agent.trim().uppercase()) {
            "RESEARCH" -> "XAVIER"
            "PLANNING" -> "FURY"
            "CODING" -> "ROCKET"
            "FINANCE" -> "STRANGE"
            "WRITER" -> "FRIDAY"
            else -> agent.trim().uppercase()
        }
        return specialist(id)
    }

    fun specialists(): List<FurySpecialist> = registry.toList()

    fun specialist(id: String): FurySpecialist? =
        registry.firstOrNull { it.id == id.trim().uppercase() }

    fun classifyRisk(goal: String): FuryRisk {
        val normalized = goal.lowercase()
        return if (sensitivePatterns.any { it.containsMatchIn(normalized) }) {
            FuryRisk.SENSITIVE
        } else {
            FuryRisk.ROUTINE
        }
    }

    /**
     * Produces a proposed specialist sequence.
     * This is a plan, not permission to execute the work.
     */
    fun createPlan(goal: String): FuryMissionPlan {
        val cleanGoal = goal.trim().take(1000)
        require(cleanGoal.isNotBlank()) { "Mission objective cannot be empty." }

        val text = cleanGoal.lowercase()
        val selected = mutableListOf<String>()

        fun add(id: String) {
            if (id != "FURY" && id !in selected) selected.add(id)
        }

        val coding = listOf("code", "coding", "app", "software", "debug", "program", "develop")
            .any { it in text }
        val research = listOf("research", "search", "find", "investigate", "compare", "verify")
            .any { it in text }
        val finance = listOf("finance", "stock", "market", "investment", "budget", "money")
            .any { it in text }
        val security = listOf("security", "privacy", "threat", "permission", "vulnerability")
            .any { it in text }
        val knowledge = listOf("remember", "memory", "knowledge", "organize documents")
            .any { it in text }
        val communication = listOf("write", "draft", "translate", "summarize", "reply")
            .any { it in text }

        if (coding) {
            add("XAVIER")
            add("ROCKET")
            add("ULTRON")
        }
        if (research) add("XAVIER")
        if (finance) {
            add("XAVIER")
            add("STRANGE")
        }
        if (security) add("ULTRON")
        if (knowledge) add("VISION")
        if (communication) add("FRIDAY")

        if (selected.isEmpty()) add("XAVIER")

        val risk = classifyRisk(cleanGoal)
        val steps = selected.take(6).mapIndexed { index, specialistId ->
            FuryMissionStep(
                id = "FURY-${index + 1}",
                specialistId = specialistId,
                objective = if (selected.size == 1) cleanGoal
                    else "Contribute specialist work toward: $cleanGoal",
                risk = risk,
                requiresApproval = risk == FuryRisk.SENSITIVE
            )
        }

        return FuryMissionPlan(
            goal = cleanGoal,
            steps = steps,
            requiresApproval = risk == FuryRisk.SENSITIVE
        )
    }

    fun validate(plan: FuryMissionPlan): Boolean {
        if (plan.coordinator != "FURY") return false
        if (plan.goal.isBlank() || plan.goal.length > 1000) return false
        if (plan.steps.isEmpty() || plan.steps.size > 6) return false
        if (plan.steps.map { it.id }.distinct().size != plan.steps.size) return false

        val expectedRisk = classifyRisk(plan.goal)
        if (plan.requiresApproval != (expectedRisk == FuryRisk.SENSITIVE)) return false

        for (step in plan.steps) {
            if (step.id.isBlank() || step.objective.isBlank() || step.objective.length > 500) return false
            if (specialist(step.specialistId) == null) return false
            if (step.risk != expectedRisk) return false
            if (expectedRisk == FuryRisk.SENSITIVE && !step.requiresApproval) return false
            if (expectedRisk == FuryRisk.ROUTINE && step.requiresApproval) return false
        }
        return true
    }
}

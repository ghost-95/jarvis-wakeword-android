package com.jarvis.wakeword

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FuryCoordinatorTest {

    @Test
    fun sensitivePlanRequiresApprovalAndValidates() {
        val plan = FuryCoordinator.createPlan("send the report")

        assertTrue(plan.requiresApproval)
        assertTrue(plan.steps.all { it.requiresApproval })
        assertTrue(FuryCoordinator.validate(plan))
    }

    @Test
    fun validationRejectsSensitivePlanWithoutApproval() {
        val plan = FuryCoordinator.createPlan("send the report")
            .copy(requiresApproval = false)

        assertFalse(FuryCoordinator.validate(plan))
    }

    @Test
    fun validationRejectsUnknownSpecialist() {
        val plan = FuryCoordinator.createPlan("research battery technology")
        val invalidStep = plan.steps.first().copy(specialistId = "UNKNOWN")
        val invalidPlan = plan.copy(steps = listOf(invalidStep))

        assertFalse(FuryCoordinator.validate(invalidPlan))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyMissionGoalIsRejected() {
        FuryCoordinator.createPlan("  ")
    }
}

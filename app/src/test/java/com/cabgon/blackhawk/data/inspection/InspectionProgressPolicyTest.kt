package com.cabgon.blackhawk.data.inspection

import org.junit.Assert.assertEquals
import org.junit.Test

class InspectionProgressPolicyTest {
    @Test fun untouchedAndEmptyInspectionsRemainDraft() {
        assertEquals("draft", InspectionProgressPolicy.deriveState(doneItems = 0, totalItems = 451))
        assertEquals("draft", InspectionProgressPolicy.deriveState(doneItems = 0, totalItems = 0))
    }

    @Test fun partialWorkIsInProgress() {
        assertEquals("in_progress", InspectionProgressPolicy.deriveState(doneItems = 1, totalItems = 451))
        assertEquals("in_progress", InspectionProgressPolicy.deriveState(doneItems = 450, totalItems = 451))
    }

    @Test fun completingTheLastTaskRequiresExplicitClosure() {
        assertEquals("ready_to_close", InspectionProgressPolicy.deriveState(doneItems = 451, totalItems = 451))
        assertEquals("ready_to_close", InspectionProgressPolicy.deriveState(doneItems = 1, totalItems = 1))
    }

    @Test fun reducingTheApplicableTaskTotalCanMakeExistingProgressReadyToClose() {
        assertEquals("ready_to_close", InspectionProgressPolicy.deriveState(doneItems = 7, totalItems = 6))
    }

    @Test fun aMissingPositiveTaskTotalCannotBecomeReadyToClose() {
        assertEquals("in_progress", InspectionProgressPolicy.deriveState(doneItems = 1, totalItems = 0))
    }
}

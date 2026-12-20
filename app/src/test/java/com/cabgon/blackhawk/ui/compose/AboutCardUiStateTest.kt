package com.cabgon.blackhawk.ui.compose

import com.cabgon.blackhawk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AboutCardUiStateTest {
    private val card = AboutCardUiState(title = "IADS", icon = R.drawable.ic_manual)

    @Test
    fun omitsProgressUnlessTotalIsPositive() {
        assertNull(card.progress)
        assertNull(card.copy(total = 0, available = 2).progress)
        assertNull(card.copy(total = -1, available = 2).progress)
    }

    @Test
    fun computesFractionAndClampsCountsToTheProgressRange() {
        val packageCard = card.copy(total = 4)
        assertEquals(0f, packageCard.copy(available = -1).progress)
        assertEquals(0f, packageCard.progress)
        assertEquals(0.75f, packageCard.copy(available = 3).progress)
        assertEquals(1f, packageCard.copy(available = 4).progress)
        assertEquals(1f, packageCard.copy(available = 5).progress)
    }
}

package com.cabgon.blackhawk.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ContentChannelPublicationTest {
    @Test fun historicalContentReceivesANewPublicationVersion() {
        assertEquals(10L, nextPublicationVersion(9L, 5L))
        assertEquals(11L, nextPublicationVersion(10L, 5L))
    }

    @Test fun handlesFirstPublicationAndChannelsBehindTheirReleaseHistory() {
        assertEquals(1L, nextPublicationVersion(null))
        assertEquals(10L, nextPublicationVersion(3L, 9L))
    }

    @Test fun rejectsInvalidVersionsAndOverflow() {
        assertThrows(IllegalArgumentException::class.java) { nextPublicationVersion(4.5) }
        assertThrows(IllegalArgumentException::class.java) { nextPublicationVersion(-1L) }
        assertThrows(ArithmeticException::class.java) { nextPublicationVersion(Long.MAX_VALUE) }
    }
}

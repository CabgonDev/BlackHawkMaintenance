package com.cabgon.blackhawk.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WbPartsUrlPolicyTest {
    @Test
    fun acceptsHttpsFromBothWbPartsHosts() {
        val canonical = "https://www.wbparts.com/rfq/example/123.html"
        val apex = "https://wbparts.com/search.cfm?q=123"

        assertEquals(canonical, PartRepo.allowedPageUrl(canonical)?.toString())
        assertEquals(apex, PartRepo.allowedPageUrl(apex)?.toString())
    }

    @Test
    fun rejectsCleartextAndUnapprovedOrigins() {
        listOf(
            "http://www.wbparts.com/search.cfm?q=123",
            "https://example.com/",
            "https://www.wbparts.com.example.com/",
            "https://www.wbparts.com@example.com/",
            "https://example.com@www.wbparts.com/",
            "https://www.wbparts.com:444/",
            "file:///example"
        ).forEach { url -> assertNull(url, PartRepo.allowedPageUrl(url)) }
    }
}

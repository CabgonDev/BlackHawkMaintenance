package com.cabgon.blackhawk.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response
import java.net.SocketTimeoutException

class WbPartsContractTest {
    private fun fixture(name: String) = javaClass.getResource("/wbparts/v1/$name.html")!!.readText()

    @Test fun searchAndDetailFixturesPreservePartAndCanonicalOrigin() {
        val result = PartRepo.parseSearchHtml("ABC123", fixture("search"), PartRepo.searchPageUrl("ABC123")) {
            it to fixture("detail")
        }!!
        assertEquals("ABC123", result.partNumber)
        assertEquals("5310-00-123-4567", result.nsn)
        assertEquals("Fixture retaining nut", result.description)
        assertTrue(result.pageUrl!!.startsWith("https://www.wbparts.com/"))
    }

    @Test fun emptyIncompleteAndUnapprovedResponsesFailClosed() {
        assertNull(PartRepo.parseSearchHtml("ABC", "", PartRepo.searchPageUrl("ABC")))
        assertNull(PartRepo.parseSearchHtml("ABC", "<html><p>Unavailable</p></html>", PartRepo.searchPageUrl("ABC")))
        assertNull(PartRepo.parseSearchHtml("ABC", fixture("search"), "https://example.com/"))
    }

    @Test fun detailTimeoutPreservesUsableSearchResult() {
        val result = PartRepo.parseSearchHtml("ABC123", fixture("search"), PartRepo.searchPageUrl("ABC123")) {
            throw SocketTimeoutException("synthetic timeout")
        }
        assertEquals("ABC123", result?.partNumber)
    }

    @Test fun networkTimeoutHttpErrorAndIncompleteBodyReturnNoResult() = runBlocking {
        assertNull(PartRepo.searchPartInfo("ABC", { throw SocketTimeoutException() }))
        assertNull(PartRepo.searchPartInfo("ABC", { Response.error(503, "unavailable".toResponseBody()) }))
        assertNull(PartRepo.searchPartInfo("ABC", { Response.success("") }))
    }

    @Test fun cancellationIsPropagatedToTheScreenOwner() = runBlocking {
        try {
            PartRepo.searchPartInfo("ABC", { throw CancellationException("screen closed") })
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
    }
}

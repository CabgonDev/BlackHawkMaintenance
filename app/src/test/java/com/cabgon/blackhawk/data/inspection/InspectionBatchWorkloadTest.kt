package com.cabgon.blackhawk.data.inspection

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InspectionBatchWorkloadTest {
    private val workload = InspectionBatchWorkload(waitBeforeRetry = {})

    @Test fun createsMoreThanFiveHundredItemsBeforePublishingTheHeader() = runBlocking {
        val store = Creation()
        workload.create((0..1000).toList(), store)
        assertEquals(listOf(400, 400, 201), store.chunkSizes)
        assertEquals(1001, store.items.size)
        assertTrue(store.published)
    }

    @Test fun lostChunkAcknowledgementRetriesTheSameIdsWithoutDuplicates() = runBlocking {
        val store = Creation(failChunk = 1, failures = 1)
        workload.create((0..800).toList(), store)
        assertEquals(801, store.items.size)
        assertEquals(listOf(400, 400, 400, 1), store.chunkSizes)
        assertTrue(store.published)
    }

    @Test fun partialFailureKeepsCreationHiddenAndTheSameOperationCanResume() = runBlocking {
        val store = Creation(failChunk = 1, failures = 3)
        assertThrows(IOException::class.java) { runBlocking { workload.create((0..800).toList(), store) } }
        assertFalse(store.published)
        workload.create((0..800).toList(), store)
        assertEquals(801, store.items.size)
        assertTrue(store.published)
    }

    @Test fun completedOperationIsNeverReseededAfterALostFinalAcknowledgement() = runBlocking {
        val store = Creation()
        workload.create((0..800).toList(), store)
        store.items[7] = 999
        workload.create((0..800).toList(), store)
        assertEquals(999, store.items[7])
        assertEquals(listOf(400, 400, 1), store.chunkSizes)
    }

    @Test fun aRemoteDeletionTombstonePreventsAStaleCreationJournalFromRecreatingItems() = runBlocking {
        val store = Creation()
        workload.create((0..800).toList(), store)
        // Another device deletes the remote operation while this device retains its creation journal.
        store.items.clear()
        store.remotelyDeleted = true
        store.published = false
        workload.create((0..800).toList(), store)
        assertTrue(store.items.isEmpty())
        assertFalse(store.published)
        assertEquals(listOf(400, 400, 1), store.chunkSizes)
    }

    @Test fun deleteKeepsTheHeaderUntilEveryPageHasBeenRemovedAndCanResume() = runBlocking {
        val store = Deletion()
        assertThrows(IOException::class.java) { runBlocking { workload.delete(store) } }
        assertFalse(store.headerDeleted)
        assertEquals(601, store.items.size)
        workload.delete(store)
        assertTrue(store.headerDeleted)
        assertTrue(store.items.isEmpty())
        assertTrue(store.chunkSizes.all { it <= 400 })
    }

    @Test fun cancellationIsNeverRetriedOrPublished() = runBlocking {
        val store = Creation(cancel = true)
        assertThrows(CancellationException::class.java) { runBlocking { workload.create(listOf(1), store) } }
        assertEquals(1, store.chunkSizes.size)
        assertFalse(store.published)
    }

    private class Creation(
        val failChunk: Int = -1,
        var failures: Int = 0,
        val cancel: Boolean = false
    ) : InspectionBatchWorkload.CreationStore<Int> {
        val items = linkedMapOf<Int, Int>()
        val chunkSizes = mutableListOf<Int>()
        var published = false
        var remotelyDeleted = false
        override suspend fun prepare() = !published && !remotelyDeleted
        override suspend fun writeChunk(items: List<IndexedValue<Int>>) {
            chunkSizes += items.size
            if (cancel) throw CancellationException()
            if (items.first().index / 400 == failChunk && failures-- > 0) {
                // A server may commit successfully while the client loses the response.
                items.forEach { this.items[it.index] = it.value }
                throw IOException("lost acknowledgement")
            }
            items.forEach { this.items[it.index] = it.value }
        }
        override suspend fun publish() { published = true }
    }

    private class Deletion : InspectionBatchWorkload.DeletionStore {
        val items = (0..1000).map(Int::toString).toMutableSet()
        val chunkSizes = mutableListOf<Int>()
        var failures = 3
        var headerDeleted = false
        override suspend fun prepare() {}
        override suspend fun nextPage(limit: Int) = items.take(limit)
        override suspend fun deleteChunk(ids: List<String>) {
            chunkSizes += ids.size
            if (items.size <= 601 && failures-- > 0) throw IOException("offline")
            items.removeAll(ids.toSet())
        }
        override suspend fun finish() { check(items.isEmpty()); headerDeleted = true }
    }
}

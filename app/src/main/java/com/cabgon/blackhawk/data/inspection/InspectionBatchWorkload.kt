package com.cabgon.blackhawk.data.inspection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Each chunk is idempotent. The header is published/deleted only after every chunk succeeds. */
internal class InspectionBatchWorkload(
    private val shouldRetry: (Exception) -> Boolean = { true },
    private val waitBeforeRetry: suspend (Long) -> Unit = { delay(it) }
) {
    interface CreationStore<T> {
        /** False means this operation was already published; never reseed its checked items. */
        suspend fun prepare(): Boolean
        suspend fun writeChunk(items: List<IndexedValue<T>>)
        suspend fun publish()
    }

    interface DeletionStore {
        suspend fun prepare()
        suspend fun nextPage(limit: Int): List<String>
        suspend fun deleteChunk(ids: List<String>)
        suspend fun finish()
    }

    suspend fun <T> create(items: List<T>, store: CreationStore<T>) {
        require(items.isNotEmpty()) { "El checklist no contiene tareas." }
        if (!retry { store.prepare() }) return
        items.withIndex().toList().chunked(MAX_OPERATIONS).forEach { chunk ->
            retry { store.writeChunk(chunk) }
        }
        retry { store.publish() }
    }

    suspend fun delete(store: DeletionStore) {
        retry { store.prepare() }
        while (true) {
            val ids = retry { store.nextPage(MAX_OPERATIONS) }
            if (ids.isEmpty()) break
            check(ids.size <= MAX_OPERATIONS)
            retry { store.deleteChunk(ids) }
        }
        retry { store.finish() }
    }

    private suspend fun <T> retry(operation: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (++attempt >= 3 || !shouldRetry(failure)) throw failure
                waitBeforeRetry(100L * attempt)
            }
        }
    }

    companion object { const val MAX_OPERATIONS = 400 }
}

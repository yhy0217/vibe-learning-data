package com.faire.catalogs.products.perftest

import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexingResultHandler
import com.faire.search.elasticsearch.indexer.ElasticsearchMultiIndexer
import com.faire.search.elasticsearch.indexer.IndexingDeleteRequest
import com.faire.search.elasticsearch.indexer.IndexingRequest
import com.faire.search.elasticsearch.indexer.IndexingUpdateRequest
import com.faire.search.elasticsearch.indexer.RefreshStrategy
import com.faire.search.elasticsearch.indexer.TestElasticsearchMultiIndexer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass
import kotlin.time.Duration
import kotlin.time.TimeSource

enum class ElasticsearchWriteOperation {
    INDEX,
    UPDATE,
    DELETE,
}

/** One batch the calling thread handed to the Elasticsearch indexer and how long it waited for it. */
data class ElasticsearchWrite(
    val operation: ElasticsearchWriteOperation,
    val documentCount: Int,
    val duration: Duration,
)

/**
 * Wraps the indexer and times every write made on the recording thread. The indexer sends bulk requests from its own
 * executor while the caller waits, so this is how long the calling thread waited on Elasticsearch.
 */
@Singleton
class ElasticsearchWriteRecorder @Inject internal constructor(
    private val delegate: TestElasticsearchMultiIndexer,
) : ElasticsearchMultiIndexer by delegate {
    @Volatile
    private var activeRecording: ActiveRecording? = null

    /** Runs [block] and returns each write it made on the calling thread, in call order. */
    fun recordOnCurrentThread(block: () -> Unit): List<ElasticsearchWrite> {
        check(activeRecording == null) { "ElasticsearchWriteRecorder is already recording" }
        val recording = ActiveRecording(Thread.currentThread())
        activeRecording = recording
        try {
            block()
        } finally {
            activeRecording = null
        }
        return recording.writes.toList()
    }

    override fun indexBatch(
        batch: List<IndexingRequest>,
        elasticsearchIndexType: ElasticsearchIndexType,
        resultHandler: ElasticsearchIndexingResultHandler,
        refreshStrategy: RefreshStrategy,
        targetAliasOverride: List<AliasedElasticsearchIndex.Alias>,
    ) = timed(ElasticsearchWriteOperation.INDEX, batch.size) {
        delegate.indexBatch(batch, elasticsearchIndexType, resultHandler, refreshStrategy, targetAliasOverride)
    }

    override fun updateBatch(
        elasticsearchIndexType: ElasticsearchIndexType,
        updates: List<IndexingUpdateRequest>,
        indexableClass: KClass<*>,
        resultHandler: ElasticsearchIndexingResultHandler,
        refreshStrategy: RefreshStrategy,
    ) = timed(ElasticsearchWriteOperation.UPDATE, updates.size) {
        delegate.updateBatch(elasticsearchIndexType, updates, indexableClass, resultHandler, refreshStrategy)
    }

    override fun deleteBatch(
        batch: List<IndexingDeleteRequest>,
        elasticsearchIndexType: ElasticsearchIndexType,
        resultHandler: ElasticsearchIndexingResultHandler,
        refreshStrategy: RefreshStrategy,
    ) = timed(ElasticsearchWriteOperation.DELETE, batch.size) {
        delegate.deleteBatch(batch, elasticsearchIndexType, resultHandler, refreshStrategy)
    }

    private fun timed(operation: ElasticsearchWriteOperation, documentCount: Int, write: () -> Unit) {
        val recording = activeRecording?.takeIf { it.thread === Thread.currentThread() }
        if (recording == null) {
            write()
            return
        }

        val start = TimeSource.Monotonic.markNow()
        try {
            write()
        } finally {
            recording.writes += ElasticsearchWrite(
                operation = operation,
                documentCount = documentCount,
                duration = start.elapsedNow(),
            )
        }
    }

    private class ActiveRecording(val thread: Thread) {
        val writes = mutableListOf<ElasticsearchWrite>()
    }
}

internal object ElasticsearchWriteRecorderModule : KAbstractModule() {
    override fun configure() {
        bind<ElasticsearchMultiIndexer>().to<ElasticsearchWriteRecorder>()
    }
}

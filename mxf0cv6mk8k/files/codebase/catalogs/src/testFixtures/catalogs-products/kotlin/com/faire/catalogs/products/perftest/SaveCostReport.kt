package com.faire.catalogs.products.perftest

import kotlin.time.Duration

private val SQS_QUEUE_TABLE_NUMBER_COLUMNS = setOf(1, 2)

private val SQS_PUBLISH_TABLE_NUMBER_COLUMNS = setOf(0, 1, 2, 3)

private val ELASTICSEARCH_WRITE_TABLE_NUMBER_COLUMNS = setOf(0, 2, 3)

private val ELASTICSEARCH_INDEX_TABLE_NUMBER_COLUMNS = setOf(1, 2, 3)

data class SqsSendBatchCall(
    val queueName: String,
    val messageCount: Int,
)

class SaveCostReport internal constructor(
    val sql: SqlReport,
    val sendBatchCalls: List<SqsSendBatchCall>,
    /** Each `publishMessages` call on the saving thread, in call order. */
    val publishes: List<SqsPublish>,
    /** The latency the in-memory SQS added to every `sendMessageBatch` call. */
    val simulatedSendBatchLatency: Duration,
    /** The `SQS_PUBLISH_MAX_PARALLEL_BATCHES` value the save ran with. */
    val maxParallelSendBatchCalls: Int,
    /** Elasticsearch bulk requests the save caused, from any thread. */
    val bulkCalls: List<ElasticsearchBulkCall>,
    /** Each batch the saving thread handed to the Elasticsearch indexer, in call order. */
    val elasticsearchWrites: List<ElasticsearchWrite>,
    /** The latency the in-memory Elasticsearch added to every bulk request. */
    val simulatedBulkLatency: Duration,
    val wallTime: Duration,
) {
    /** Total time the saving thread waited in SQS publishes. */
    val sqsBlockedTime: Duration
        get() = publishes.fold(Duration.ZERO) { total, publish -> total + publish.duration }

    /** Total time the saving thread waited on Elasticsearch writes. */
    val elasticsearchBlockedTime: Duration
        get() = elasticsearchWrites.fold(Duration.ZERO) { total, write -> total + write.duration }

    fun render(): String {
        val summary = listOf(
            "wall time: ${wallTime.inWholeMilliseconds} ms",
            "sqs: ${sendBatchCalls.size} sendMessageBatch calls, ${sendBatchCalls.sumOf { it.messageCount }} messages, " +
                "${publishes.size} publishMessages calls",
            "sqs blocked time: ${sqsBlockedTime.inWholeMilliseconds} ms, " +
                "${simulatedSendBatchLatency.inWholeMilliseconds} ms simulated per sendMessageBatch, " +
                "up to $maxParallelSendBatchCalls in flight per publish",
            "elasticsearch: ${bulkCalls.size} bulk calls, ${bulkCalls.sumOf { it.operationCount }} operations, " +
                "${bulkCalls.sumOf { it.requestBytes }} bytes, ${elasticsearchWrites.size} indexer calls",
            "elasticsearch blocked time: ${elasticsearchBlockedTime.inWholeMilliseconds} ms, " +
                "${simulatedBulkLatency.inWholeMilliseconds} ms simulated per bulk call",
        )
        val tables = renderPublishTable() + renderQueueTable() + renderElasticsearchWriteTable() +
            renderElasticsearchIndexTable()
        return (summary + tables + "" + sql.render()).joinToString("\n")
    }

    private fun renderPublishTable(): List<String> {
        if (publishes.isEmpty()) return listOf()
        val rows = publishes.mapIndexed { index, publish ->
            listOf(
                (index + 1).toString(),
                publish.sendBatchCalls.toString(),
                publish.messageCount.toString(),
                publish.duration.inWholeMilliseconds.toString(),
            )
        }
        return listOf("") + TextTable.render(
            listOf(listOf("publish", "calls", "messages", "ms")) + rows,
            rightAlignedColumns = SQS_PUBLISH_TABLE_NUMBER_COLUMNS,
        )
    }

    private fun renderElasticsearchWriteTable(): List<String> {
        if (elasticsearchWrites.isEmpty()) return listOf()
        val rows = elasticsearchWrites.mapIndexed { index, write ->
            listOf(
                (index + 1).toString(),
                write.operation.name.lowercase(),
                write.documentCount.toString(),
                write.duration.inWholeMilliseconds.toString(),
            )
        }
        return listOf("") + TextTable.render(
            listOf(listOf("write", "operation", "documents", "ms")) + rows,
            rightAlignedColumns = ELASTICSEARCH_WRITE_TABLE_NUMBER_COLUMNS,
        )
    }

    private fun renderElasticsearchIndexTable(): List<String> {
        if (bulkCalls.isEmpty()) return listOf()
        val rows = bulkCalls
            .groupBy { it.index }
            .toSortedMap()
            .map { (index, calls) ->
                listOf(
                    index,
                    calls.size.toString(),
                    calls.sumOf { it.operationCount }.toString(),
                    calls.sumOf { it.requestBytes }.toString(),
                )
            }
        return listOf("") + TextTable.render(
            listOf(listOf("index", "calls", "operations", "bytes")) + rows,
            rightAlignedColumns = ELASTICSEARCH_INDEX_TABLE_NUMBER_COLUMNS,
        )
    }

    private fun renderQueueTable(): List<String> {
        if (sendBatchCalls.isEmpty()) return listOf()
        val rows = sendBatchCalls
            .groupBy { it.queueName }
            .toSortedMap()
            .map { (queueName, calls) ->
                listOf(queueName, calls.size.toString(), calls.sumOf { it.messageCount }.toString())
            }
        return listOf("") + TextTable.render(
            listOf(listOf("queue", "calls", "messages")) + rows,
            rightAlignedColumns = SQS_QUEUE_TABLE_NUMBER_COLUMNS,
        )
    }
}

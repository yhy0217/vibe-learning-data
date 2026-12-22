package com.faire.catalogs.products.perftest

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.InMemoryAmazonSqs
import com.faire.settings.JobSettings
import com.faire.settings.Settings
import jakarta.inject.Inject
import kotlin.time.TimeSource
import kotlin.time.toKotlinDuration

class SaveCostRecorder @Inject internal constructor(
    private val sqlRecorder: SqlRecorder,
    private val sqsPublishRecorder: SqsPublishRecorder,
    private val elasticsearchWriteRecorder: ElasticsearchWriteRecorder,
    private val inMemoryAmazonSqs: InMemoryAmazonSqs,
    private val inMemoryElasticsearch: InMemoryElasticsearch,
    private val queueConfigs: Map<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val settings: Settings,
) {
    /**
     * Runs [block] on the calling thread and returns its SQL, the `sendMessageBatch` and Elasticsearch bulk calls it
     * made, how long it waited on SQS and Elasticsearch, and its wall time. Queued jobs never run in this harness, so
     * the report only covers the request's own work.
     */
    fun record(block: () -> Unit): SaveCostReport {
        val earlierSendBatchCalls = inMemoryAmazonSqs.recordedSendBatchCalls().size
        val earlierBulkCalls = inMemoryElasticsearch.recordedBulkCalls().size
        val maxParallelSendBatchCalls = settings.get(JobSettings.SQS_PUBLISH_MAX_PARALLEL_BATCHES)
        val start = TimeSource.Monotonic.markNow()
        lateinit var sql: SqlReport
        lateinit var elasticsearchWrites: List<ElasticsearchWrite>
        val publishes = sqsPublishRecorder.recordOnCurrentThread {
            elasticsearchWrites = elasticsearchWriteRecorder.recordOnCurrentThread {
                sql = sqlRecorder.recordOnCurrentThread(block)
            }
        }
        val wallTime = start.elapsedNow()

        val queueNamesByUrl = queueConfigs.values.associate { it.queueUrl to it.queueName }
        val sendBatchCalls = inMemoryAmazonSqs.recordedSendBatchCalls()
            .drop(earlierSendBatchCalls)
            .map { SqsSendBatchCall(queueName = queueNamesByUrl.getValue(it.queueUrl), messageCount = it.messageCount) }
        return SaveCostReport(
            sql = sql,
            sendBatchCalls = sendBatchCalls,
            publishes = publishes,
            simulatedSendBatchLatency = inMemoryAmazonSqs.sendBatchDelay.toKotlinDuration(),
            maxParallelSendBatchCalls = maxParallelSendBatchCalls,
            bulkCalls = inMemoryElasticsearch.recordedBulkCalls().drop(earlierBulkCalls),
            elasticsearchWrites = elasticsearchWrites,
            simulatedBulkLatency = inMemoryElasticsearch.bulkDelay,
            wallTime = wallTime,
        )
    }
}

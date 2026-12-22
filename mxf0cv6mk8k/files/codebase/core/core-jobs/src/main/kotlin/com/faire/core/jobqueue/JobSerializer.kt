package com.faire.core.jobqueue

import com.faire.core.encode.Encoder
import com.faire.core.encode.Gzip
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.jobqueue.amazons3.S3JobUploader
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.MessageQueuePublisher
import com.faire.core.jobqueue.amazonsqs.PendingMessage
import com.faire.core.jobqueue.amazonsqs.QueueId
import com.faire.core.jobqueue.amazonsqs.metrics.JobMessageSizeMetric
import com.faire.core.logging.LoggingMdc
import com.faire.metrics.MetricsClient
import com.faire.metrics.UnsafeMetricLabel
import com.google.gson.Gson
import jakarta.inject.Inject
import java.time.Duration

/**
 * Handles serializing a [MqJob] instance into a [PendingMessage] that can be sent to the job subsystem.
 *
 * This includes potentially uploading the job to S3 if it is too large for the job subsystem.
 */
internal class JobSerializer @Inject constructor(
    private val configVars: ConfigVars,
    private val gson: Gson,
    private val metricsClient: MetricsClient,
    private val messageQueuePublisher: MessageQueuePublisher,
    private val queueConfigs: MutableMap<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val s3JobUploader: S3JobUploader,
) {
    fun prepareMessage(
        job: MqJob,
        delay: Duration,
        extraMetadata: Map<String, String> = mapOf(),
    ): PendingMessage<MqJob> {
        val config = queueConfigs.getValue(job::class.java)

        val metadata = LinkedHashMap(extraMetadata)
        if (LoggingMdc.rootOperationId() != null) {
            metadata[JobPublisher.ROOT_OPERATION_ID_HEADER_NAME] = LoggingMdc.rootOperationId()!!
        }
        if (LoggingMdc.rootOperationType() != null) {
            metadata[JobPublisher.ROOT_OPERATION_TYPE_HEADER_NAME] = LoggingMdc.rootOperationType()!!
        }
        if (LoggingMdc.operationId() != null) {
            metadata[JobPublisher.PARENT_OPERATION_ID_HEADER_NAME] = LoggingMdc.operationId()!!
        }
        if (LoggingMdc.operationType() != null) {
            metadata[JobPublisher.PARENT_OPERATION_TYPE_HEADER_NAME] = LoggingMdc.operationType()!!
        }

        var message = messageQueuePublisher.createMessage(
            queueId = QueueId(config.queueUrl!!),
            body = gson.toJson(job, config.jobClass),
            delay = delay,
            metadata = metadata,
            sideData = job,
        )

        JobMessageSizeMetric.record(
            message.computedSize,
            JobMessageSizeMetric.Labels.QUEUE_NAME withValue config.queueName,
        )

        // If the message is too large try compressing it.
        if (configVars.getBoolean(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE)
            && message.computedSize >= messageQueuePublisher.maxSupportedMessageSize
        ) {
            val uncompressedLen = message.body.length.toDouble()

            val compressedBody = Gzip.encodeToBase64String(message.body)

            metadata[Encoder.CONTENT_ENCODING] = Gzip.contentEncoding

            message = messageQueuePublisher.createMessage(
                queueId = QueueId(config.queueUrl!!),
                body = compressedBody,
                delay = delay,
                metadata = metadata,
                sideData = job,
            )

            // Measure compression count and efficacy.
            metricsClient.addDistributionMeasureV2(
                metricName = METRIC_MESSAGE_BODY_COMPRESSION,
                value = message.body.length / uncompressedLen,
                labels = listOf(
                    UnsafeMetricLabel("queue", config.queueName),
                    UnsafeMetricLabel("encoding", Gzip.contentEncoding),
                ),
            )
        }

        var jobSizeLimit = messageQueuePublisher.maxSupportedMessageSize
        var jobTooLargeMessage =
            "Message too large for SQS: ${message.computedSize} > $jobSizeLimit of type ${job.javaClass.simpleName}"
        if (configVars.getBoolean(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE)) {
            jobSizeLimit = S3JobUploader.S3_MAX_FILE_BYTES
            jobTooLargeMessage = "Message too large for S3: ${message.computedSize} > ${S3JobUploader.S3_MAX_FILE_BYTES}" +
                " of type ${job.javaClass.simpleName}"
        }

        require(message.computedSize <= jobSizeLimit) {
            // Measure how often we error due to size. Note: This can be compared with compression count, overall job
            // count, and number of objects uploaded to S3 to determine how often compression reduces us past the maximum.
            metricsClient.incrementCounter(
                identifier = METRIC_MESSAGE_BODY_TOO_BIG,
                labels = listOf(UnsafeMetricLabel("queue", config.queueName)),
            )

            jobTooLargeMessage
        }

        // If the message is still too large, try uploading it to S3.
        if (configVars.getBoolean(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE)
            && message.computedSize > messageQueuePublisher.maxSupportedMessageSize
        ) {
            val s3Body = s3JobUploader.upload(message.body)

            metadata[S3JobUploader.STORED_IN_S3] = "true"
            message = messageQueuePublisher.createMessage(
                queueId = QueueId(config.queueUrl!!),
                body = s3Body,
                delay = delay,
                metadata = metadata,
                sideData = job,
            )
        }

        return message
    }

    companion object {
        const val METRIC_MESSAGE_BODY_COMPRESSION = "job.message.body.compression"
        const val METRIC_MESSAGE_BODY_TOO_BIG = "faire.job.message.body.too_big"
    }
}

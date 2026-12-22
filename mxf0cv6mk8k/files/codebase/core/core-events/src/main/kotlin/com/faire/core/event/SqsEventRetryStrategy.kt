package com.faire.core.event

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LoggingMdc
import com.google.gson.Gson
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.encodeUtf8
import org.slf4j.MDC

/**
 * EventRetryStrategy that uses SQS for per-service event consumers.
 * Failed events are published to SQS retry queue and can be consumed by any pod.
 */
class SqsEventRetryStrategy @AssistedInject constructor(
    private val jobPublisher: JobPublisher,
    private val gson: Gson,
    @Assisted private val streamName: StreamName,
) : EventRetryStrategy {

    override fun retryForDeserializationFailure(
        eventWrapperBase64: String,
        headers: Map<String, ByteArray>,
    ) {
        withRootOperationLoggingContext(
            rootOperationId = headers[ROOT_OPERATION_ID_HEADER]?.toString(Charsets.UTF_8),
            rootOperationType = headers[ROOT_OPERATION_TYPE_HEADER]?.toString(Charsets.UTF_8),
        ) {
            jobPublisher.publish(
                job = EventRetryJob(
                    streamName = streamName,
                    eventWrapperBase64 = eventWrapperBase64,
                    consumerName = null,
                    headers = headers,
                ),
            )
        }
    }

    override fun <E : Event> retryForConsumptionFailure(
        eventWrapper: EventWrapper<E>,
        consumerName: String,
    ) {
        val eventWrapperBase64 = gson.toJson(eventWrapper).encodeUtf8().base64()
        withRootOperationLoggingContext(
            rootOperationId = eventWrapper.root_operation_id,
            rootOperationType = eventWrapper.root_operation_type,
        ) {
            jobPublisher.publish(
                job = EventRetryJob(
                    streamName = streamName,
                    eventWrapperBase64 = eventWrapperBase64,
                    consumerName = consumerName,
                ),
            )
        }
    }

    private inline fun withRootOperationLoggingContext(
        rootOperationId: String?,
        rootOperationType: String?,
        body: () -> Unit,
    ) {
        val originalContext = LoggingMdc.saveLoggingContext()
        try {
            if (rootOperationId != null && rootOperationType != null) {
                LoggingMdc.patchLoggingContext(
                    map = mapOf(
                        LoggingMdc.ROOT_OPERATION_ID_KEY to rootOperationId,
                        LoggingMdc.ROOT_OPERATION_TYPE_KEY to rootOperationType,
                    ),
                )
            } else {
                MDC.remove(LoggingMdc.ROOT_OPERATION_ID_KEY)
                MDC.remove(LoggingMdc.ROOT_OPERATION_TYPE_KEY)
            }

            body()
        } finally {
            LoggingMdc.clear()
            val contextMap = originalContext.contextMap
            if (contextMap != null) {
                LoggingMdc.patchLoggingContext(contextMap)
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val jobPublisher: JobPublisher,
        private val gson: Gson,
    ) : EventRetryStrategy.Factory {
        override fun create(
            streamName: StreamName,
            streamId: String,
        ): EventRetryStrategy {
            return SqsEventRetryStrategy(jobPublisher, gson, streamName)
        }
    }
}

private const val ROOT_OPERATION_ID_HEADER = "root_operation_id"
private const val ROOT_OPERATION_TYPE_HEADER = "root_operation_type"

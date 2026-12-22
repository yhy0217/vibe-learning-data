package com.faire.core.event

/**
 * Some common labels used by event stream processors.
 */
object EventMetricLabels {
    const val TAG_PUBLISHED_AT = "message.enqueued"
    const val TAG_DISPATCHED_AT = "message.dispatched_at"
    const val TAG_STREAM = "stream"
    const val TAG_SHARD = "shard"
    const val TAG_EVENT_CLASS_NAME = "event.event"
    const val TAG_EVENT_CONSUMER = "event.consumer"
    const val TAG_EVENT_DATA = "event.data"
    const val TAG_PUBLISHER = "publisher"
    const val TAG_EXTERNAL = "external"
    const val TAG_STREAM_NAME = "streamname"
    const val TAG_IS_KAFKA = "is_kafka"
    const val TAG_PUBLISHER_REGION = "event.publisher_region"
    const val TAG_BATCH_SIZE = "event.batch_size"
    const val TAG_RETRY_COUNT = "event.retry_count"

    const val OPERATION_CONSUME = "event.consume"

    /**
     * Label used for metric values indicating whether events have been sucessfully processed or not.
     */
    enum class Status { Success, Failed }
}

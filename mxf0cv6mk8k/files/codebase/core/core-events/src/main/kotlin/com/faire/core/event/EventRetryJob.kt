package com.faire.core.event

import com.faire.core.jobqueue.MqJob

/**
 * Reattempt to process a record pulled down from an event stream.
 */
data class EventRetryJob(
    val streamName: StreamName,
    // EventWrapper, serialized and encoded in base64
    val eventWrapperBase64: String,
    val consumerName: String?,
    val headers: Map<String, ByteArray> = mapOf(),
) : MqJob

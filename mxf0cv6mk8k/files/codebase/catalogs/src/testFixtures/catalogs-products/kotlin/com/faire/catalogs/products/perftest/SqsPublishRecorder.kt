package com.faire.catalogs.products.perftest

import com.faire.core.jobqueue.amazonsqs.MessageQueuePublisher
import com.faire.core.jobqueue.amazonsqs.PendingMessage
import com.faire.core.jobqueue.amazonsqs.PublishResult
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration
import kotlin.time.TimeSource

/** One [MessageQueuePublisher.publishMessages] call and how long the caller waited for it. */
data class SqsPublish(
    val messageCount: Int,
    val sendBatchCalls: Int,
    val duration: Duration,
)

/**
 * Wraps the real [SqsMessageQueuePublisher] and times every [publishMessages] call made on the recording thread,
 * which is how long that thread waited on SQS.
 */
@Singleton
class SqsPublishRecorder @Inject internal constructor(
    private val delegate: SqsMessageQueuePublisher,
) : MessageQueuePublisher by delegate {
    @Volatile
    private var activeRecording: ActiveRecording? = null

    /** Runs [block] and returns each publish it made on the calling thread, in call order. */
    fun recordOnCurrentThread(block: () -> Unit): List<SqsPublish> {
        check(activeRecording == null) { "SqsPublishRecorder is already recording" }
        val recording = ActiveRecording(Thread.currentThread())
        activeRecording = recording
        try {
            block()
        } finally {
            activeRecording = null
        }
        return recording.publishes.toList()
    }

    override fun <T> publishMessages(messages: List<PendingMessage<T>>): PublishResult<T> {
        val recording = activeRecording?.takeIf { it.thread === Thread.currentThread() }
            ?: return delegate.publishMessages(messages)

        val sendBatchCalls = delegate.countNumberOfRequestsToSend(messages)
        val start = TimeSource.Monotonic.markNow()
        try {
            return delegate.publishMessages(messages)
        } finally {
            recording.publishes += SqsPublish(
                messageCount = messages.size,
                sendBatchCalls = sendBatchCalls,
                duration = start.elapsedNow(),
            )
        }
    }

    private class ActiveRecording(val thread: Thread) {
        val publishes = mutableListOf<SqsPublish>()
    }
}

internal object SqsPublishRecorderModule : KAbstractModule() {
    override fun configure() {
        bind<MessageQueuePublisher>().to<SqsPublishRecorder>()
    }
}

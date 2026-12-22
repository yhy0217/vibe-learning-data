package com.faire.core.jobqueue.amazonsqs

import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityResponse
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest
import software.amazon.awssdk.services.sqs.model.CreateQueueResponse
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest
import software.amazon.awssdk.services.sqs.model.DeleteMessageResponse
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesResponse
import software.amazon.awssdk.services.sqs.model.ListQueueTagsRequest
import software.amazon.awssdk.services.sqs.model.ListQueueTagsResponse
import software.amazon.awssdk.services.sqs.model.Message
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT
import software.amazon.awssdk.services.sqs.model.QueueAttributeName
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResultEntry
import software.amazon.awssdk.services.sqs.model.SendMessageRequest
import software.amazon.awssdk.services.sqs.model.SendMessageResponse
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesRequest
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesResponse
import software.amazon.awssdk.services.sqs.model.TagQueueRequest
import software.amazon.awssdk.services.sqs.model.TagQueueResponse
import java.time.Duration
import java.time.Instant
import java.util.PriorityQueue
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * A fake SQS message store used for testing. Methods are synchronized because publishers and consumers can call it
 * from several threads at once.
 */
@Singleton
class InMemoryJobs @Inject internal constructor(
    private val clock: Clock,
) {
    @Synchronized
    fun reset() {
        futureMessages.clear()
        receivedMessages.clear()
        messagesAdded.set(0)
    }

    /**
     * Contains an SQS message along with some metadata for testing.
     */
    data class TimedMessage(
        val message: Message,
        val runAt: Instant,
        val insertionOrder: Int,
    )

    private val futureMessages = HashMap<String, PriorityQueue<TimedMessage>>()

    private val receivedMessages = HashMap<String, MutableList<Message>>()

    // This is used to make the PriorityQueues used for futureMessages FIFO for messages with equal priority.
    private val messagesAdded = AtomicInteger()

    @Synchronized
    fun addMessage(queueUrl: String, message: Message, delaySeconds: Int) {
        val queue = futureMessages.getOrPut(queueUrl) { PriorityQueue(compareBy({ it.runAt }, { it.insertionOrder })) }

        queue.add(
            TimedMessage(
                message,
                clock.currentInstant().plusSeconds(delaySeconds.toLong()),
                messagesAdded.incrementAndGet(),
            ),
        )
    }

    @Synchronized
    fun changeMessageVisibility(queueUrl: String, receiptHandle: String, visibilityTimeout: Int) {
        val receivedQueue = receivedMessages[queueUrl] ?: return
        val messageIndex = receivedQueue.indexOfFirst { it.receiptHandle() == receiptHandle }
        if (messageIndex == -1) return

        val message = receivedQueue.removeAt(messageIndex)
        addMessage(queueUrl, message, visibilityTimeout)
    }

    @Synchronized
    fun pendingMessagesForQueue(queueUrl: String): List<TimedMessage> {
        return futureMessages[queueUrl]?.toList() ?: listOf()
    }

    @Synchronized
    fun clearPendingMessages(queueUrl: String) {
        futureMessages[queueUrl]?.clear()
    }

    @Synchronized
    fun receivedMessagesForQueue(queueUrl: String): List<Message> = receivedMessages[queueUrl]?.toList() ?: listOf()

    @Synchronized
    fun pollBatch(queueUrl: String, maxNumberOfMessages: Int): List<Message> {
        val messages = mutableListOf<Message>()

        val queue = futureMessages[queueUrl]
        if (queue != null) {
            repeat(maxNumberOfMessages) {
                if (queue.isEmpty() || queue.peek().runAt > clock.currentInstant()) {
                    return@repeat
                }

                val nextMessage = queue.poll()
                messages.add(nextMessage.message)
            }

            val receivedMessages = receivedMessages.getOrPut(queueUrl) { mutableListOf() }
            receivedMessages.addAll(messages)
        }

        return messages
    }

    @Synchronized
    fun getTimeOfRunOfNextJobInQueue(queueUrl: String): Instant? {
        return futureMessages[queueUrl]?.peek()?.runAt
    }

    @Synchronized
    fun deleteMessage(queueUrl: String, receiptHandle: String) {
        futureMessages[queueUrl]?.removeIf { it.message.receiptHandle() == receiptHandle }
        receivedMessages[queueUrl]?.removeIf { it.receiptHandle() == receiptHandle }
    }
}

/**
 * A fake SQS client used for testing that stores messages in local memory.
 */
@Singleton
class InMemoryAmazonSqs @Inject internal constructor(
    private val inMemoryJobs: InMemoryJobs,
    private val clock: Clock,
) : SqsClient {
    private val wallClock = Clock()

    var failNextSend = false

    /** Makes the next [sendMessageBatch] call, on any thread, drop and report its first entry as failed. */
    @Volatile
    var failNextBatchSendFirstJob = false

    /**
     * Simulated SQS latency for every [sendMessageBatch] call. It blocks the calling thread in real time, even when
     * the injected [Clock] is a test clock, so concurrent calls overlap the way real ones do.
     */
    @Volatile
    var sendBatchDelay: Duration = Duration.ZERO
    var tagQueueCalls = 0
    /** The [APPROXIMATE_RECEIVE_COUNT] attribute to set on messages */
    var attemptCount = 1
    var queueTags = mutableMapOf<String, Map<String, String>>()

    /** One [sendMessageBatch] call: the target queue and the number of entries in the request. */
    data class SendBatchCall(
        val queueUrl: String,
        val messageCount: Int,
    )

    private val sendBatchCallLog = ConcurrentLinkedQueue<SendBatchCall>()

    private val inFlightSendBatchCalls = AtomicInteger()

    private val maxInFlightSendBatchCalls = AtomicInteger()

    /** Returns the [sendMessageBatch] calls made since the last [reset], in call order. */
    fun recordedSendBatchCalls(): List<SendBatchCall> = sendBatchCallLog.toList()

    /** Returns the most [sendMessageBatch] calls that ran at the same time since the last [reset]. */
    fun maxConcurrentSendBatchCalls(): Int = maxInFlightSendBatchCalls.get()

    fun reset() {
        failNextSend = false
        failNextBatchSendFirstJob = false
        sendBatchDelay = Duration.ZERO
        sendBatchCallLog.clear()
        maxInFlightSendBatchCalls.set(0)
        tagQueueCalls = 0
        attemptCount = 1
        queueTags = mutableMapOf()
        inMemoryJobs.reset()
    }

    override fun serviceName(): String = SqsClient.SERVICE_NAME

    override fun close() {
    }

    override fun createQueue(createQueueRequest: CreateQueueRequest): CreateQueueResponse {
        return CreateQueueResponse.builder().queueUrl(createQueueRequest.queueName()).build()
    }

    override fun setQueueAttributes(setQueueAttributesRequest: SetQueueAttributesRequest): SetQueueAttributesResponse {
        return SetQueueAttributesResponse.builder().build()
    }

    override fun getQueueAttributes(getQueueAttributesRequest: GetQueueAttributesRequest): GetQueueAttributesResponse {
        val queueUrl = getQueueAttributesRequest.queueUrl()
        val now = clock.currentInstant()
        val pendingMessages = inMemoryJobs.pendingMessagesForQueue(queueUrl)
        val messageCounts = mapOf(
            QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES to pendingMessages.count { it.runAt <= now },
            QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_DELAYED to pendingMessages.count { it.runAt > now },
            QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE to
                inMemoryJobs.receivedMessagesForQueue(queueUrl).size,
        )
        val attributes = getQueueAttributesRequest.attributeNames()
            .mapNotNull { name -> messageCounts[name]?.let { count -> name to count.toString() } }
            .toMap()
        return GetQueueAttributesResponse.builder().attributes(attributes).build()
    }

    override fun tagQueue(tagQueueRequest: TagQueueRequest): TagQueueResponse {
        tagQueueCalls++
        val queueUrl = tagQueueRequest.queueUrl()
        queueTags[queueUrl] = queueTags.getOrElse(queueUrl) { mapOf() } + tagQueueRequest.tags()
        return TagQueueResponse.builder().build()
    }

    override fun listQueueTags(listQueueTagsRequest: ListQueueTagsRequest): ListQueueTagsResponse {
        val queueUrl = listQueueTagsRequest.queueUrl()
        return ListQueueTagsResponse.builder().tags(queueTags[queueUrl]).build()
    }

    override fun changeMessageVisibility(
        changeMessageVisibilityRequest: ChangeMessageVisibilityRequest,
    ): ChangeMessageVisibilityResponse {
        inMemoryJobs.changeMessageVisibility(
            changeMessageVisibilityRequest.queueUrl(),
            changeMessageVisibilityRequest.receiptHandle(),
            changeMessageVisibilityRequest.visibilityTimeout(),
        )
        return ChangeMessageVisibilityResponse.builder().build()
    }

    override fun sendMessage(request: SendMessageRequest): SendMessageResponse {
        check(request.delaySeconds() == null || (request.delaySeconds() >= 0 && request.delaySeconds() <= 900))

        if (failNextSend) {
            failNextSend = false
            throw RuntimeException("fake send failure")
        }

        val messageId = UUID.randomUUID().toString()

        inMemoryJobs.addMessage(
            request.queueUrl(),
            Message.builder()
                .body(request.messageBody())
                .attributes(
                    mapOf(
                        MessageSystemAttributeName.SENT_TIMESTAMP to clock.currentTimeMillis().toString(),
                        APPROXIMATE_RECEIVE_COUNT to attemptCount.toString(),
                    ),
                )
                .messageAttributes(request.messageAttributes())
                .messageId(messageId)
                .receiptHandle(UUID.randomUUID().toString())
                .build(),
            request.delaySeconds() ?: 0,
        )

        return SendMessageResponse.builder()
            .messageId(messageId)
            .build()
    }

    override fun receiveMessage(request: ReceiveMessageRequest): ReceiveMessageResponse {
        return ReceiveMessageResponse.builder()
            .messages(inMemoryJobs.pollBatch(request.queueUrl(), request.maxNumberOfMessages()))
            .build()
    }

    override fun deleteMessage(request: DeleteMessageRequest): DeleteMessageResponse {
        inMemoryJobs.deleteMessage(request.queueUrl(), request.receiptHandle())

        return DeleteMessageResponse.builder().build()
    }

    fun sendMessage(queueUrl: String, message: String): SendMessageResponse {
        return sendMessage(
            SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody(message)
                .build(),
        )
    }

    override fun sendMessageBatch(sendMessageBatchRequest: SendMessageBatchRequest): SendMessageBatchResponse {
        maxInFlightSendBatchCalls.accumulateAndGet(inFlightSendBatchCalls.incrementAndGet(), ::maxOf)
        try {
            return sendBatchEntries(sendMessageBatchRequest)
        } finally {
            inFlightSendBatchCalls.decrementAndGet()
        }
    }

    private fun sendBatchEntries(sendMessageBatchRequest: SendMessageBatchRequest): SendMessageBatchResponse {
        if (!sendBatchDelay.isZero) {
            wallClock.sleep(sendBatchDelay.toMillis())
        }
        val failFirstEntry = takeFailNextBatchSendFirstJob()
        sendBatchCallLog.add(
            SendBatchCall(
                queueUrl = sendMessageBatchRequest.queueUrl(),
                messageCount = sendMessageBatchRequest.entries().size,
            ),
        )
        var batchRequestEntries = sendMessageBatchRequest.entries()
        if (failFirstEntry) {
            // To simulate retryable failure, don't send the first job and say it failed in the response.
            batchRequestEntries = batchRequestEntries.drop(1)
        }
        val successes = mutableListOf<SendMessageBatchResultEntry>()
        for (entry in batchRequestEntries) {
            sendMessage(
                SendMessageRequest.builder()
                    .queueUrl(sendMessageBatchRequest.queueUrl())
                    .messageBody(entry.messageBody())
                    .delaySeconds(entry.delaySeconds())
                    .messageAttributes(entry.messageAttributes())
                    .build(),
            )
            successes.add(
                SendMessageBatchResultEntry.builder()
                    .id(entry.id())
                    .messageId("fake-id")
                    .build(),
            )
        }
        val response = SendMessageBatchResponse.builder()
            .successful(successes)
            .build()
        if (failFirstEntry) {
            return response.toBuilder()
                .failed(
                    BatchResultErrorEntry.builder()
                        .id(sendMessageBatchRequest.entries().first().id())
                        .senderFault(false)
                        .message("fake-failure")
                        .build(),
                )
                .build()
        }

        return response
    }

    @Synchronized
    private fun takeFailNextBatchSendFirstJob(): Boolean {
        val fail = failNextBatchSendFirstJob
        failNextBatchSendFirstJob = false
        return fail
    }
}

@Singleton
internal class InMemoryAmazonSqsMessageDeleter @Inject constructor(
    private val inMemoryJobs: InMemoryJobs,
) : AmazonSqsMessageDeleter {
    override fun deleteMessage(queueUrl: String, receiptHandle: String) {
        inMemoryJobs.deleteMessage(queueUrl, receiptHandle)
    }
}

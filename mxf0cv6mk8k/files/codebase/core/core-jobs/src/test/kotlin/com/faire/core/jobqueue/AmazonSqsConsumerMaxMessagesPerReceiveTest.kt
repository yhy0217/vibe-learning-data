package com.faire.core.jobqueue

import com.faire.common.Randoms
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobsDynamicConfigProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.google.common.util.concurrent.MoreExecutors
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.Message
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse

private const val QUEUE_NAME = "sample-capped-queue"
private const val QUEUE_URL = "https://sqs.us-east-1.amazonaws.com/000000000000/$QUEUE_NAME"

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerMaxMessagesPerReceiveTest {
    private val clock = TestClock()
    private val gson = Gson()
    private val receiveRequests = mutableListOf<ReceiveMessageRequest>()

    private val sqsClient = mockk<SqsClient>(relaxed = true) {
        every { receiveMessage(any<ReceiveMessageRequest>()) } answers {
            receiveRequests += firstArg<ReceiveMessageRequest>()
            ReceiveMessageResponse.builder().messages(listOf(message())).build()
        }
    }

    @Test
    fun `default queue still requests the adaptive batch size`() {
        val consumer = consumer(AmazonSqsQueueConfig.MAX_MESSAGES_PER_RECEIVE)

        consumer.receiveMessages()
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
        consumer.receiveMessages()

        assertThat(receiveRequests.map { it.maxNumberOfMessages() })
            .containsExactly(AmazonSqsConsumer.MAX_BATCH_SIZE / 2, AmazonSqsConsumer.MAX_BATCH_SIZE)
    }

    @Test
    fun `a cap of one requests a single message even when the batch size is larger`() {
        val consumer = consumer(maxMessagesPerReceive = 1)
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE

        consumer.receiveMessages()

        assertThat(receiveRequests.single().maxNumberOfMessages()).isEqualTo(1)
    }

    @Test
    fun `the adaptive batch size never exceeds the cap`() {
        val consumer = consumer(maxMessagesPerReceive = 3)

        consumer.runOnce()
        consumer.runOnce()

        assertThat(consumer.batchSize).isEqualTo(3)
        assertThat(receiveRequests.map { it.maxNumberOfMessages() }).containsExactly(3, 3)
    }

    @Test
    fun `the adaptive batch size of a default queue grows to the SQS maximum`() {
        val consumer = consumer(AmazonSqsQueueConfig.MAX_MESSAGES_PER_RECEIVE)

        consumer.runOnce()

        assertThat(consumer.batchSize).isEqualTo(AmazonSqsConsumer.MAX_BATCH_SIZE)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, -1, 11])
    fun `a cap outside the SQS range is rejected`(maxMessagesPerReceive: Int) {
        assertThatThrownBy { config(maxMessagesPerReceive) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining(QUEUE_NAME)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 11])
    fun `the builder rejects a cap outside the SQS range`(maxMessagesPerReceive: Int) {
        assertThatThrownBy {
            AmazonSqsQueueConfig.builder<SampleJob>().maxMessagesPerReceive(maxMessagesPerReceive)
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun config(maxMessagesPerReceive: Int): AmazonSqsQueueConfig<SampleJob> = AmazonSqsQueueConfig(
        queueName = QUEUE_NAME,
        jobClass = SampleJob::class.java,
        handlerClass = SampleJobHandler::class.java,
        maxMessagesPerReceive = maxMessagesPerReceive,
    ).apply { queueUrl = QUEUE_URL }

    private fun consumer(maxMessagesPerReceive: Int): AmazonSqsConsumer = AmazonSqsConsumer(
        sqsClient = sqsClient,
        gson = gson,
        tracer = MockTracer(),
        randoms = mockk<Randoms>(relaxed = true),
        jobsDynamicConfigProvider = mockk<JobsDynamicConfigProvider>(relaxed = true) {
            every { isConsumerDisabled(any()) } returns false
            every { isQueueHighPriority(any()) } returns false
            every { isJobDisabled(any()) } returns false
            every { getJobTimeoutSeconds(any()) } returns 0L
        },
        jobTicketMaster = mockk(relaxed = true),
        config = config(maxMessagesPerReceive),
        handlerProvider = SampleJobHandler().asProvider(),
        decoders = mutableMapOf(),
        s3JobUploader = mockk(relaxed = true),
        clock = clock,
        workerExecutor = MoreExecutors.newDirectExecutorService(),
        jobHandlerScopedRunner = mockk<JobHandlerScopedRunner>(relaxed = true) {
            every {
                runWithContextSeed(any<MqJob>(), any(), any(), any(), any<() -> JobRun>())
            } answers {
                lastArg<() -> JobRun>().invoke()
            }
        },
        messageDeleter = mockk(relaxed = true),
        leaseExtender = mockk(relaxed = true),
        settings = mockk(relaxed = true),
        invariantFactory = mockk(relaxed = true),
    )

    private fun message(): Message = Message.builder()
        .messageId("msg-1")
        .receiptHandle("receipt-1")
        .body(gson.toJson(SampleJob()))
        .attributes(
            mapOf(
                MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT to "1",
                MessageSystemAttributeName.SENT_TIMESTAMP to clock.currentTimeMillis().toString(),
            ),
        )
        .build()

    private class SampleJob : MqJob

    @TagProductArea(ProductArea.JOBS)
    private class SampleJobHandler : JobHandler<SampleJob> {
        override fun handle(job: SampleJob): JobRun = JobRun.done()
    }
}

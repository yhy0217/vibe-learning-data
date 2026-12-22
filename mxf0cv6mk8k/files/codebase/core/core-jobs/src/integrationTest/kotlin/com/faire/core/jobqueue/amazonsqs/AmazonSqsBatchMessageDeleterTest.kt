package com.faire.core.jobqueue.amazonsqs

import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequest
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequestEntry
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchResponse
import java.util.concurrent.CompletableFuture

@TagProductArea(ProductArea.JOBS)
@DisableInjectorCache
internal class AmazonSqsBatchMessageDeleterTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsTestModule(useDirectExecutor = false),
            NoopTicketedJobsModule,
            TestSessionDataProviderForJobsModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<SqsAsyncClient>().to<FakeAmazonSqsAsyncClient>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var amazonSqsBatchMessageDeleter: AmazonSqsBatchMessageDeleter

    @Inject
    private lateinit var amazonSqsAsyncClient: FakeAmazonSqsAsyncClient

    @Inject
    @ForSqsConsumerDispatch
    private lateinit var scheduledExecutorService: FakeScheduledExecutorService

    @Test
    fun `deleting 10 messages triggers a flush`() {
        val receipts = (0..9).map { "receipt-$it" }
        receipts.map { amazonSqsBatchMessageDeleter.deleteMessage("test-queue", it) }

        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests).hasSize(1)
        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests[0].queueUrl()).isEqualTo("test-queue")
        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests[0].entries()).containsExactlyElementsOf(
            receipts.mapIndexed { i, h -> DeleteMessageBatchRequestEntry.builder().id("$i").receiptHandle(h).build() },
        )

        // The next delete request shouldn't contain the flushed messages.
        amazonSqsBatchMessageDeleter.deleteMessage("test-queue", "receipt-100")
        clock.advance(1000)
        scheduledExecutorService.tick()
        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests).hasSize(2)
        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests[1].queueUrl()).isEqualTo("test-queue")
        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests[1].entries()).containsExactly(
            DeleteMessageBatchRequestEntry.builder().id("0").receiptHandle("receipt-100").build(),
        )
    }

    @Test
    fun `delete messages from multiple queues and wait`() {
        amazonSqsBatchMessageDeleter.deleteMessage("queue-1", "receipt-1")
        amazonSqsBatchMessageDeleter.deleteMessage("queue-2", "receipt-2")
        clock.advance(1000)
        scheduledExecutorService.tick()

        assertThat(amazonSqsAsyncClient.deleteMessageBatchRequests).hasSize(2)
        assertThat(
            amazonSqsAsyncClient.deleteMessageBatchRequests.map { request ->
                Pair(request.queueUrl(), request.entries())
            },
        ).containsExactlyInAnyOrder(
            Pair("queue-1", listOf(DeleteMessageBatchRequestEntry.builder().id("0").receiptHandle("receipt-1").build())),
            Pair("queue-2", listOf(DeleteMessageBatchRequestEntry.builder().id("0").receiptHandle("receipt-2").build())),
        )
    }

    @Singleton
    private class FakeAmazonSqsAsyncClient @Inject constructor() : SqsAsyncClient {
        val deleteMessageBatchRequests: MutableList<DeleteMessageBatchRequest> = mutableListOf()

        override fun deleteMessageBatch(deleteMessageBatchRequest: DeleteMessageBatchRequest?): CompletableFuture<DeleteMessageBatchResponse> {
            requireNotNull(deleteMessageBatchRequest)
            deleteMessageBatchRequests.add(deleteMessageBatchRequest)
            return CompletableFuture()
        }

        override fun close() {}

        override fun serviceName(): String = "sqs"
    }
}

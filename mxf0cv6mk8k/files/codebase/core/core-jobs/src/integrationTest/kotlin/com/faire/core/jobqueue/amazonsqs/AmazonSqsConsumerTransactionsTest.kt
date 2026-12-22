package com.faire.core.jobqueue.amazonsqs

import com.faire.api.isInstanceOf
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.amazonsqs.InMemoryAmazonSqs.SendBatchCall
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerTransactionsTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .extraModules(AmazonSqsConsumerTestModule())
        .build()

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var inMemorySqsClient: InMemoryAmazonSqs

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobHandler: TestJobHandler

    private lateinit var consumer: AmazonSqsConsumer
    private lateinit var queueUrl: String

    @Before
    fun setup() {
        amazonSqsInitializer.createQueues("test", "test")
        queueUrl = TEST_JOB_CONFIG.queueUrl!!
        consumer = consumerFactory.get(TEST_JOB_CONFIG, jobHandler.asProvider())
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
    }

    @After
    fun tearDown() {
        TEST_JOB_CONFIG.queueUrl = null
        TEST_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `job enqueued after commit`() {
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        assertThat(consumer.receiveMessages()).hasSize(1)
        assertThat(inMemorySqsClient.recordedSendBatchCalls()).containsExactly(testQueueBatch(messageCount = 1))
    }

    @Test
    fun `jobs enqueued after commit in batches`() {
        transactor.callPrimary {
            repeat(12) {
                jobPublisher.publish(TestJob())
            }
        }

        assertThat(consumer.receiveMessages()).hasSize(10)
        assertThat(consumer.receiveMessages()).hasSize(2)
        assertThat(inMemorySqsClient.recordedSendBatchCalls())
            .containsExactly(testQueueBatch(messageCount = 10), testQueueBatch(messageCount = 2))
    }

    @Test
    fun `job not published after rollback`() {
        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publish(TestJob())
                throw RuntimeException()
            }
        }.isInstanceOf(RuntimeException::class.java)

        assertThat(consumer.receiveMessages()).isEmpty()

        // State should be cleared so the next transaction doesn't keep the jobs.
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `job batch enqueued after commit`() {
        transactor.callPrimary {
            jobPublisher.publishInBatch(listOf(TestJob()))

            assertThat(consumer.receiveMessages()).isEmpty()
        }

        assertThat(consumer.receiveMessages()).hasSize(1)
        assertThat(inMemorySqsClient.recordedSendBatchCalls()).containsExactly(testQueueBatch(messageCount = 1))
    }

    @Test
    fun `job batch not published after rollback`() {
        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publishInBatch(listOf(TestJob()))
                throw RuntimeException()
            }
        }.isInstanceOf(RuntimeException::class.java)

        assertThat(consumer.receiveMessages()).isEmpty()

        // State should be cleared so the next transaction doesn't keep the jobs.
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    private fun testQueueBatch(messageCount: Int): SendBatchCall =
        SendBatchCall(queueUrl = queueUrl, messageCount = messageCount)
}

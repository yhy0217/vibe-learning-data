package com.faire.core.jobqueue

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.JobWithHandlerProvidesOwnTransactionalGuarantee
import com.faire.core.jobqueue.amazonsqs.JobWithHandlerProvidesOwnTransactionalGuarantee.Companion.JOB_NOT_USE_JOB_TICKET_FOR_TRANSACTIONAL_GUARANTEE_CONFIG
import com.faire.core.jobqueue.amazonsqs.TestHandlerProvidesOwnTransactionGuarantee
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class JobWithHandlerProvidesOwnTransactionalGuaranteeTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsTestModule(
                testJobConfigs = listOf(JOB_NOT_USE_JOB_TICKET_FOR_TRANSACTIONAL_GUARANTEE_CONFIG),
            ),
            NoopLeaseModule,
            TestSessionDataProviderForJobsModule,
            TestTicketedJobModule,
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var handlerProvidesOwnTransactionGuarantee: TestHandlerProvidesOwnTransactionGuarantee

    @Inject
    private lateinit var clock: TestClock

    private lateinit var consumer: AmazonSqsConsumer

    @Before
    fun setup() {
        amazonS3.shouldCheckNotInTransactionForPutObject = false
        amazonSqsInitializer.createQueues("test", "test")
        consumer = consumerFactory.get(
            JOB_NOT_USE_JOB_TICKET_FOR_TRANSACTIONAL_GUARANTEE_CONFIG,
            handlerProvidesOwnTransactionGuarantee.asProvider(),
        )
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
    }

    @After
    fun tearDown() {
        JOB_NOT_USE_JOB_TICKET_FOR_TRANSACTIONAL_GUARANTEE_CONFIG.queueUrl = null
        JOB_NOT_USE_JOB_TICKET_FOR_TRANSACTIONAL_GUARANTEE_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `job with jobHandlerProvidesOwnTransactionalGuarantee equals true should not generate ticket`() {
        transactor.callPrimary {
            jobPublisher.publish(JobWithHandlerProvidesOwnTransactionalGuarantee())
        }
        // Account for the race-reducing delay.
        clock.advance(Duration.ofSeconds(1))

        val message = consumer.receiveMessages().single()
        assertThat(message.messageAttributes()[RealJobPublisher.JOB_TICKET_ATTRIBUTE_NAME]).isNull()
    }
}

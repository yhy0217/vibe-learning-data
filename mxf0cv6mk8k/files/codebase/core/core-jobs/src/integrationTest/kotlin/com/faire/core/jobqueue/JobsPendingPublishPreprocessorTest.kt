package com.faire.core.jobqueue

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Companion.MERGE_IDS_TEST_JOB_CONFIG
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class JobsPendingPublishPreprocessorTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsQueueInstallerModule(MERGE_IDS_TEST_JOB_CONFIG),
            AmazonSqsTestModule(),
            DefaultSettingsModule(),
            NoopLeaseModule,
            TestSessionDataProviderForJobsModule,
            TestTicketedJobModule,
        )
        .build()

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var handler: MergeIdsTestJobHandler

    private lateinit var consumer: AmazonSqsConsumer

    @Before
    fun setup() {
        amazonSqsInitializer.createQueues("test", "test")
        consumer = consumerFactory.get(MERGE_IDS_TEST_JOB_CONFIG, handler.asProvider())
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
    }

    @After
    fun tearDown() {
        MERGE_IDS_TEST_JOB_CONFIG.queueUrl = null
        MERGE_IDS_TEST_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `multiple jobs merged`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1)))
            jobPublisher.publish(MergeIdsTestJob(listOf(2)))
            jobPublisher.publish(MergeIdsTestJob(listOf(3)))
        }

        // Account for the race-reducing delay.
        clock.advance(Duration.ofSeconds(1))

        val messages = consumer.receiveMessages()
        assertThat(messages.single().body()).isEqualTo(gson.toJson(MergeIdsTestJob(ids = listOf(1, 2, 3))))
    }
}

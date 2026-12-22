package com.faire.core.jobqueue

import com.faire.api.hasRootCauseInstanceOf
import com.faire.api.isIncorrectWriteModeException
import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.context.ActionScopedSyntheticTrafficContextModule
import com.faire.core.context.ActionScopedWriteModeContextModule
import com.faire.core.context.SyntheticTrafficContext.Companion.SYNTHETIC_TRAFFIC_HEADER
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.InMemoryAmazonSqs
import com.faire.core.jobqueue.amazonsqs.InMemoryAmazonSqs.SendBatchCall
import com.faire.core.jobqueue.amazonsqs.InMemoryJobs
import com.faire.core.jobqueue.amazonsqs.SqsPublishParallelism
import com.faire.core.jobqueue.amazonsqs.TestJob
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.amazonsqs.TestJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.DefaultEmptyActionScopedOptionalRequestInformationModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.WriteModeAdjudicatorModule
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.test.FaireTestRule
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.util.UUID

private class OtherQueueTestJob : TestJob()

private val OTHER_QUEUE_TEST_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "other-queue-test-jobs",
    jobClass = OtherQueueTestJob::class.java,
    handlerClass = TestJobHandler::class.java,
    messageDelayMillis = 1L,
)

@TagProductArea(ProductArea.JOBS)
internal class RealJobPublisherTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutWriteModeModule()
        .extraModules(
            DefaultEmptyActionScopedOptionalRequestInformationModule,
            ActionScopedSyntheticTrafficContextModule,
            ActionScopedWriteModeContextModule,
            AmazonSqsTestModule(installNoOpJobDependencies = false),
            AmazonSqsQueueInstallerModule(TEST_JOB_CONFIG),
            AmazonSqsQueueInstallerModule(OTHER_QUEUE_TEST_JOB_CONFIG),
            NoopLeaseModule,
            TestTicketedJobModule,
            WriteModeAdjudicatorModule,
            TestSessionDataProviderModule(),
        )
        .build()

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: RealJobPublisher

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var inMemoryAmazonSqs: InMemoryAmazonSqs

    @Inject
    private lateinit var jobTicketMaster: JobTicketMaster

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Before
    fun setup() {
        amazonSqsInitializer.createQueues("test", "test")
    }

    @After
    fun cleanup() {
        sessionDataProvider.remove()
    }

    @Test
    fun `message with publish delay is published delayed`() {
        jobPublisher.publish(TestJob(), Duration.ofSeconds(1))

        assertThat(inMemoryJobs.pendingMessagesForQueue(TEST_JOB_CONFIG.queueUrl!!).single().runAt)
            .isEqualTo(clock.currentInstant().plusSeconds(1))
    }

    @Test
    fun `jobs for two queues published in one transaction are sent in per-queue batches`() {
        transactor.callPrimary {
            repeat(11) { jobPublisher.publish(TestJob()) }
            repeat(2) { jobPublisher.publish(OtherQueueTestJob()) }
        }

        val testQueueUrl = TEST_JOB_CONFIG.queueUrl!!
        val otherQueueUrl = OTHER_QUEUE_TEST_JOB_CONFIG.queueUrl!!
        assertThat(inMemoryAmazonSqs.recordedSendBatchCalls()).containsExactlyInAnyOrder(
            SendBatchCall(queueUrl = testQueueUrl, messageCount = 10),
            SendBatchCall(queueUrl = testQueueUrl, messageCount = 1),
            SendBatchCall(queueUrl = otherQueueUrl, messageCount = 2),
        )
    }

    @Test
    fun `pre-commit publish failure rolls back the transaction and its job tickets`() {
        assertThatThrownBy { publishJobsForTwoQueuesWithOneFailingBatch() }
            .hasRootCauseInstanceOf<JobPublishingFailedException>()

        assertThat(inMemoryAmazonSqs.recordedSendBatchCalls()).containsExactly(
            SendBatchCall(queueUrl = TEST_JOB_CONFIG.queueUrl!!, messageCount = 10),
        )
        assertNoJobTicketWasCommitted()
    }

    @Test
    fun `pre-commit publish failure with parallel sends rolls back the transaction and its job tickets`() {
        assertThatThrownBy {
            SqsPublishParallelism.withMaxParallelBatches(8) {
                publishJobsForTwoQueuesWithOneFailingBatch()
            }
        }.hasRootCauseInstanceOf<JobPublishingFailedException>()

        assertThat(inMemoryAmazonSqs.recordedSendBatchCalls()).hasSize(3)
        assertNoJobTicketWasCommitted()
    }

    @Test
    fun `message with negative publish delay is published immediately`() {
        jobPublisher.publish(TestJob(), Duration.ofSeconds(-1))

        assertThat(inMemoryJobs.pendingMessagesForQueue(TEST_JOB_CONFIG.queueUrl!!).single().runAt)
            .isEqualTo(clock.currentInstant())
    }

    @Test
    fun `message with historical publishAt is published immediately`() {
        jobPublisher.delayedPublish(TestJob(), clock.currentDateTime().minusHours(1))

        assertThat(inMemoryJobs.pendingMessagesForQueue(TEST_JOB_CONFIG.queueUrl!!).single().runAt)
            .isEqualTo(clock.currentInstant())
    }

    @Test
    fun `message within a synthetic traffic request is never enqueued`() {
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(SYNTHETIC_TRAFFIC_HEADER to "true"),
            enterActionScope = true,
        ) {
            jobPublisher.publish(TestJob(), Duration.ofSeconds(1))
        }

        assertThat(inMemoryJobs.pendingMessagesForQueue(TEST_JOB_CONFIG.queueUrl!!)).isEmpty()
    }

    @Test
    fun `message is silently skipped in read-only mode for non-employee session`() {
        sessionDataProvider.set(
            user = BasicUser(
                type = User.Type.USER,
                token = Token.generate<USER>().id,
                retailerToken = Token.generate<RETAILER>().id,
                firstName = "Test",
                lastName = "Retailer",
                emailAddress = UUID.randomUUID().toString() + "@example.com",
                active = true,
                blacklisted = false,
                isEmployee = false,
                roles = listOf(UserRole.RETAILER),
                profileImage = Image(),
            ),
            writeMode = WriteMode.WRITE_MODE_RO,
        )

        jobPublisher.publish(TestJob(), Duration.ofSeconds(1))

        assertThat(inMemoryJobs.pendingMessagesForQueue(TEST_JOB_CONFIG.queueUrl!!)).isEmpty()
    }

    @Test
    fun `publish throws IncorrectWriteModeException in read-only mode for employee session`() {
        sessionDataProvider.set(
            user = BasicUser(
                type = User.Type.ADMIN,
                token = Token.generate<USER>().id,
                firstName = "Test",
                lastName = "Admin",
                emailAddress = UUID.randomUUID().toString() + "@faire.com",
                active = true,
                blacklisted = false,
                isEmployee = true,
                roles = listOf(UserRole.ADMIN),
                profileImage = Image(),
            ),
            writeMode = WriteMode.WRITE_MODE_RO,
        )

        assertThatThrownBy { jobPublisher.publish(TestJob(), Duration.ofSeconds(1)) }
            .isIncorrectWriteModeException(
                "Cannot publish jobs in read-only mode. " +
                    "Request INTERNAL_EDIT_MODE (App-FaireAdmin-<Env>-EditMode) access via Opal to enable write operations.",
            )
    }

    private fun publishJobsForTwoQueuesWithOneFailingBatch() {
        inMemoryAmazonSqs.failNextBatchSendFirstJob = true
        transactor.callPrimary {
            repeat(11) { jobPublisher.publish(TestJob()) }
            repeat(2) { jobPublisher.publish(OtherQueueTestJob()) }
        }
    }

    private fun assertNoJobTicketWasCommitted() {
        val publishedMessages = listOf(TEST_JOB_CONFIG, OTHER_QUEUE_TEST_JOB_CONFIG)
            .flatMap { inMemoryJobs.pendingMessagesForQueue(it.queueUrl!!) }
        assertThat(publishedMessages).isNotEmpty()
        assertThat(publishedMessages).allSatisfy { timedMessage ->
            val ticket = JobTicket.fromMetadata(timedMessage.message.messageAttributes())!!
            assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()
        }
    }
}

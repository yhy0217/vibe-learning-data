package com.faire.core.jobqueue

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Companion.MERGE_IDS_TEST_JOB_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Rule
import org.junit.Test

/**
 * Regression coverage for [TestJobPublisher.reset] restoring
 * [TestJobPublisher.immediatelyProcessJobsWithZeroDelay], not just the job queues.
 *
 * The [com.faire.test.FaireTestRule] injector is cached across the test methods of a class, so a
 * flag flipped by one test method stays flipped for the next unless [TestJobPublisher.reset] puts
 * it back. Both methods below assert the seeded value on entry and then flip it, so whichever
 * method the runner executes second fails if [TestJobPublisher.reset] stops restoring it. Fixing
 * the method order is therefore unnecessary: the coverage holds either way.
 */
@TagProductArea(ProductArea.JOBS)
internal class TestJobPublisherResetTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsQueueInstallerModule(MERGE_IDS_TEST_JOB_CONFIG),
            AmazonSqsTestModule(
                jobPublisherClass = TestJobPublisher::class.java,
            ),
            NoopLeaseModule,
            TestSessionDataProviderForJobsModule,
            TestTicketedJobModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<TestJobProcessor>().to<SynchronousTestJobProcessor>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @After
    fun tearDown() {
        MERGE_IDS_TEST_JOB_CONFIG.queueUrl = null
        MERGE_IDS_TEST_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `zero-delay flag is seeded at the start of one test method`() {
        assertFlagIsSeededThenFlipIt()
    }

    @Test
    fun `zero-delay flag is seeded again after another test method flipped it`() {
        assertFlagIsSeededThenFlipIt()
    }

    private fun assertFlagIsSeededThenFlipIt() {
        assertThat(jobPublisher.immediatelyProcessJobsWithZeroDelay).isTrue()

        jobPublisher.immediatelyProcessJobsWithZeroDelay = false
    }
}

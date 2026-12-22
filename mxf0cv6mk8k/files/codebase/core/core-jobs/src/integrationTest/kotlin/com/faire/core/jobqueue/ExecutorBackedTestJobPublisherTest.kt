package com.faire.core.jobqueue

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.PUBLISH_JOB_RECURSIVE
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Companion.MERGE_IDS_TEST_JOB_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Regression coverage for the executor-backed [TestJobProcessor] path used by [TestJobPublisher].
 *
 * [TestJobPublisherTest] covers the publisher semantics with the synchronous processor. This file
 * focuses on the executor lifecycle that only exists in the executor-backed variant. The
 * [com.faire.test.FaireTestRule] injector is cached for the whole test class, but
 * [com.faire.core.executors.TestFaireExecutors] is closed after each test method. The second test
 * therefore verifies that the singleton [ExecutorTestJobProcessor] recreates its pool instead of
 * reusing the executor closed by the previous method.
 */
@TagProductArea(ProductArea.JOBS)
internal class ExecutorBackedTestJobPublisherTest {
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
                    bind<TestJobProcessor>().to<ExecutorTestJobProcessor>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Before
    fun setup() {
        jobPublisher.runJobs(shouldRunJobs = true)
    }

    @After
    fun tearDown() {
        MERGE_IDS_TEST_JOB_CONFIG.queueUrl = null
        MERGE_IDS_TEST_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `executor-backed publisher can process jobs in one test method`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1), PUBLISH_JOB_RECURSIVE))
        }

        assertThat(jobPublisher.publishedJobs(MERGE_IDS_TEST_JOB_CONFIG.jobClass).map { it.ids })
            .containsExactly(listOf(1), listOf())
    }

    @Test
    fun `executor-backed publisher recreates its executor after previous test teardown`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(2), PUBLISH_JOB_RECURSIVE))
        }

        assertThat(jobPublisher.publishedJobs(MERGE_IDS_TEST_JOB_CONFIG.jobClass).map { it.ids })
            .containsExactly(listOf(2), listOf())
    }
}

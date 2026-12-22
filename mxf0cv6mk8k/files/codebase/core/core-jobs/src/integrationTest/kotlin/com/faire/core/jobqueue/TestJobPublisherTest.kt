package com.faire.core.jobqueue

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.PUBLISH_JOB_RECURSIVE
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.PUBLISH_JOB_RECURSIVE_IN_TRANSACTION
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.THROW_IN_TRANSACTION
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Companion.MERGE_IDS_TEST_JOB_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class TestJobPublisherTest {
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
                    install(AmazonSqsQueueInstallerModule(SEEDED_SCOPE_TEST_JOB_CONFIG))
                    install(object : ActionScopedProviderModule() {
                        override fun configureProviders() {
                            bindSeedData(SeededJobContext::class)
                        }
                    })
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var seededJobContextProvider: ActionScoped<SeededJobContext>

    @Inject
    private lateinit var seededScopeTestJobHandler: SeededScopeTestJobHandler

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
    fun `TestJobPublisher can Preprocess Jobs`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1)))
            jobPublisher.publish(MergeIdsTestJob(listOf(2)))
            jobPublisher.publish(MergeIdsTestJob(listOf(3)))
        }

        assertThat(jobPublisher.publishedJobs(MERGE_IDS_TEST_JOB_CONFIG.jobClass).single().ids)
            .isEqualTo(listOf(1, 2, 3))
    }

    @Test
    fun `TestJobPublisher can Preprocess Jobs when they publish jobs recursively`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1), PUBLISH_JOB_RECURSIVE))
            jobPublisher.publish(MergeIdsTestJob(listOf(2), PUBLISH_JOB_RECURSIVE))
            jobPublisher.publish(MergeIdsTestJob(listOf(3), PUBLISH_JOB_RECURSIVE))
        }

        val allJobs = jobPublisher.publishedJobs(MERGE_IDS_TEST_JOB_CONFIG.jobClass)
        assertThat(allJobs.map { it.ids }).containsExactly(listOf(1, 2, 3), listOf(1, 2), listOf(1), listOf())
    }

    @Test
    fun `TestJobPublisher can Preprocess Jobs when they publish jobs recursively in nested transactions`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1), PUBLISH_JOB_RECURSIVE_IN_TRANSACTION))
            jobPublisher.publish(MergeIdsTestJob(listOf(2), PUBLISH_JOB_RECURSIVE_IN_TRANSACTION))
            jobPublisher.publish(MergeIdsTestJob(listOf(3), PUBLISH_JOB_RECURSIVE_IN_TRANSACTION))
        }

        val allJobs = jobPublisher.publishedJobs(MERGE_IDS_TEST_JOB_CONFIG.jobClass)
        assertThat(allJobs.map { it.ids }).containsExactly(listOf(1, 2, 3), listOf(1, 2), listOf(1), listOf())
    }

    @Test
    fun `TestJobPublisher can Preprocess Jobs when they throw exceptions in nested transactions`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1), THROW_IN_TRANSACTION))
            jobPublisher.publish(MergeIdsTestJob(listOf(2), THROW_IN_TRANSACTION))
            jobPublisher.publish(MergeIdsTestJob(listOf(3), THROW_IN_TRANSACTION))
        }

        assertThat(jobPublisher.publishedJobs(MERGE_IDS_TEST_JOB_CONFIG.jobClass).single().ids)
            .isEqualTo(listOf(1, 2, 3))

        assertThat(TestErrorAppender.takeLastEntry()!!.message)
            .isEqualTo("job finished job.name=MergeIdsTestJobHandler job.state=RETRY job.message=throw!")
    }

    @Test
    fun `delayed jobs published in a transaction are queued only once it commits`() {
        transactor.callPrimary {
            jobPublisher.publish(MergeIdsTestJob(listOf(1)), Duration.ofMinutes(1))

            assertThat(jobPublisher.delayedJobs<MergeIdsTestJob>()).isEmpty()
        }

        assertThat(jobPublisher.delayedJobs<MergeIdsTestJob>().map { it.ids }).containsExactly(listOf(1))
    }

    @Test
    fun `delayed jobs published in a rolled back transaction are dropped`() {
        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publish(MergeIdsTestJob(listOf(1)), Duration.ofMinutes(1))
                error("rolled back")
            }
        }.hasMessage("rolled back")

        assertThat(jobPublisher.delayedJobs<MergeIdsTestJob>()).isEmpty()
    }

    @Test
    fun `synchronous processing uses a fresh scope seeded by the job`() {
        val publisherContext = SeededJobContext("publisher")

        actionScoper.with(mapOf(seedMapEntry(publisherContext))) {
            assertThat(seededJobContextProvider.get()).isSameAs(publisherContext)

            jobPublisher.publish(SeededScopeTestJob("handler"))

            assertThat(seededJobContextProvider.get()).isSameAs(publisherContext)
        }

        with(seededScopeTestJobHandler.handledContext!!) {
            assertThat(value).isEqualTo("handler")
            assertThat(this).isNotSameAs(publisherContext)
        }
    }
}

private data class SeededJobContext(val value: String)

private data class SeededScopeTestJob(val contextValue: String) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> = mapOf(seedMapEntry(SeededJobContext(contextValue)))
}

@Singleton
@TagProductArea(ProductArea.JOBS)
private class SeededScopeTestJobHandler @Inject constructor(
    private val seededJobContextProvider: ActionScoped<SeededJobContext>,
) : JobHandler<SeededScopeTestJob> {
    var handledContext: SeededJobContext? = null
        private set

    override fun handle(job: SeededScopeTestJob): JobRun {
        handledContext = seededJobContextProvider.get()
        return JobRun.done()
    }
}

private val SEEDED_SCOPE_TEST_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "seeded-scope-test",
    jobClass = SeededScopeTestJob::class.java,
    handlerClass = SeededScopeTestJobHandler::class.java,
)

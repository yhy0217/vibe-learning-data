package com.faire.core.jobqueue.amazonsqs

import com.faire.cluster.leasing.LeaseModule
import com.faire.cluster.leasing.RealLeaseManager
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.jobqueue.amazonsqs.metrics.JobLeaseCountMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.redis.FakeRedisModule
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.JobSettings
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsInitializerLeaseTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        // make sure we don't run `LeaseLifecycleListener` which can take over leases
        .withoutLifecycle()
        .extraModules(
            AmazonSqsTestModule(
                testJobConfigs = listOf(
                    TEST_1_PER_WORKER_CONFIG,
                    TEST_2_PER_WORKER_CONFIG,
                    TEST_5_PER_SERVICE_CONFIG,
                ),
            ),
            DefaultSettingsModule(),
            NoopTicketedJobsModule,
            TestSessionDataProviderForJobsModule,
            LeaseModule,
            FakeRedisModule,
        )
        .build()

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var leaseManager: RealLeaseManager

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @After
    fun tearDown() {
        TEST_1_PER_WORKER_CONFIG.queueUrl = null
        TEST_1_PER_WORKER_CONFIG.deadLetterQueueUrl = null

        TEST_2_PER_WORKER_CONFIG.queueUrl = null
        TEST_2_PER_WORKER_CONFIG.deadLetterQueueUrl = null

        TEST_5_PER_SERVICE_CONFIG.queueUrl = null
        TEST_5_PER_SERVICE_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `sets leases using LEASED_JOB_MULTIPLICITY for ConsumerCount_PerWorker`() {
        settingsMutator.writeSingleValue(JobSettings.FORCE_JOB_LEASING, true)

        amazonSqsInitializer.resizeLeasedQueueConsumers()

        val poolsByDomain = leaseManager.leasePools.associateBy { it.domain }
        assertThat(poolsByDomain).containsKeys(
            "sqs:test:workertest1",
            "sqs:test:workertest2",
            "sqs:test:servicetest5",
        )

        assertThat(poolsByDomain.getValue("sqs:test:workertest1").size).isEqualTo(5)
        assertThat(poolsByDomain.getValue("sqs:test:workertest2").size).isEqualTo(10)
        assertThat(poolsByDomain.getValue("sqs:test:servicetest5").size).isEqualTo(5)

        assertThatMetric(JobLeaseCountMetric)
            .withLabels(JobLeaseCountMetric.Labels.QUEUE_NAME withValue "workertest1")
            .hasValueOf(5)
        assertThatMetric(JobLeaseCountMetric)
            .withLabels(JobLeaseCountMetric.Labels.QUEUE_NAME withValue "workertest2")
            .hasValueOf(10)
        assertThatMetric(JobLeaseCountMetric)
            .withLabels(JobLeaseCountMetric.Labels.QUEUE_NAME withValue "servicetest5")
            .hasValueOf(5)
    }

    @Test
    fun `sets leases using ConsumerCount_PerServiceGroup`() {
        // observe - ENABLE_JOB_LEASING does not prevent job leasing from occurring on queues which configure it
        settingsMutator.writeSingleValue(JobSettings.FORCE_JOB_LEASING, false)

        amazonSqsInitializer.resizeLeasedQueueConsumers()
        val pool = leaseManager.leasePools.single()
        assertThat(pool.domain).isEqualTo("sqs:test:servicetest5")
        assertThat(pool.size).isEqualTo(5)

        val leases = pool.getLeases()
        assertThat(leases.freeLeases).hasSize(5)
        assertThat(leases.freeLeases).allMatch { it.domain == "sqs:test:servicetest5" }

        assertThatMetric(JobLeaseCountMetric)
            .withLabels(JobLeaseCountMetric.Labels.QUEUE_NAME withValue "servicetest5")
            .hasValueOf(5)
    }

    @Test
    fun `scales leases using LEASED_JOB_POOL_SCALE_PERCENT`() {
        settingsMutator.writeSingleValue(JobSettings.FORCE_JOB_LEASING, false)
        settingsMutator.writeSingleValue(JobSettings.LEASED_JOB_POOL_SCALE_PERCENT, 50)

        amazonSqsInitializer.resizeLeasedQueueConsumers()
        val pool = leaseManager.leasePools.single()
        assertThat(pool.domain).isEqualTo("sqs:test:servicetest5")
        assertThat(pool.size).isEqualTo(2)

        assertThatMetric(JobLeaseCountMetric)
            .withLabels(JobLeaseCountMetric.Labels.QUEUE_NAME withValue "servicetest5")
            .hasValueOf(2)
    }

    @Test
    fun `always provides at least 1 lease with LEASED_JOB_POOL_SCALE_PERCENT`() {
        settingsMutator.writeSingleValue(JobSettings.FORCE_JOB_LEASING, false)
        settingsMutator.writeSingleValue(JobSettings.LEASED_JOB_POOL_SCALE_PERCENT, 1)

        amazonSqsInitializer.resizeLeasedQueueConsumers()
        val pool = leaseManager.leasePools.single()
        assertThat(pool.domain).isEqualTo("sqs:test:servicetest5")
        assertThat(pool.size).isEqualTo(1)

        assertThatMetric(JobLeaseCountMetric)
            .withLabels(JobLeaseCountMetric.Labels.QUEUE_NAME withValue "servicetest5")
            .hasValueOf(1)
    }

    @Test
    fun `start and stop consumers`() {
        amazonSqsInitializer.startConsumers()
        amazonSqsInitializer.stopConsumers()
    }
}

private class Test1PerWorkerJob : MqJob
private class Test2PerWorkerJob : MqJob
private class Test5PerServiceJob : MqJob

private abstract class NoopJobHandler<T : MqJob> : JobHandler<T> {
    override fun handle(job: T): JobRun = JobRun.done()
}

@TagProductArea(ProductArea.JOBS)
@Singleton
private class Test1PerWorkerJobHandler @Inject constructor() : NoopJobHandler<Test1PerWorkerJob>()

@TagProductArea(ProductArea.JOBS)
@Singleton
private class Test2PerWorkerJobHandler @Inject constructor() : NoopJobHandler<Test2PerWorkerJob>()

@TagProductArea(ProductArea.JOBS)
@Singleton
private class Test5PerServiceJobHandler @Inject constructor() : NoopJobHandler<Test5PerServiceJob>()

private val TEST_1_PER_WORKER_CONFIG = AmazonSqsQueueConfig(
    queueName = "workertest1",
    jobClass = Test1PerWorkerJob::class.java,
    handlerClass = Test1PerWorkerJobHandler::class.java,
    consumerCount = ConsumerCount.PerWorker(1),
)

private val TEST_2_PER_WORKER_CONFIG = AmazonSqsQueueConfig(
    queueName = "workertest2",
    jobClass = Test2PerWorkerJob::class.java,
    handlerClass = Test2PerWorkerJobHandler::class.java,
    consumerCount = ConsumerCount.PerWorker(2),
)

private val TEST_5_PER_SERVICE_CONFIG = AmazonSqsQueueConfig(
    queueName = "servicetest5",
    jobClass = Test5PerServiceJob::class.java,
    handlerClass = Test5PerServiceJobHandler::class.java,
    consumerCount = ConsumerCount.PerServiceGroup(5),
)

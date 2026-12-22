package com.faire.core.jobqueue

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.DebouncerJobHandler.RunType
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FakeMysqlModule
import com.faire.persistence.redis.AsyncRedisClient
import com.faire.persistence.redis.FakeRedisModule
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.SyncWrapperRedisClient
import com.faire.persistence.redis.key.RedisKey
import com.faire.test.FaireTestRule
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.JOBS)
internal class DebouncerJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            Modules.override(FakeRedisModule).with(CountingRedisClientModule),
            TestJobPublisherModule(),
            FakeMysqlModule,
            object : KAbstractModule() {
                override fun configure() {
                    install(
                        AmazonSqsQueueConfig
                            .builder<TestJob>()
                            .queueName("test-job")
                            .handlerClass<TestDebouncerJobHandler>()
                            .buildModule(),
                    )
                    install(
                        AmazonSqsQueueConfig
                            .builder<DebouncedTestJob>()
                            .queueName("debounced-test-job")
                            .handlerClass<NoopJobHandler>()
                            .buildModule(),
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var debouncerJobHandler: TestDebouncerJobHandler

    @Inject
    private lateinit var redisClient: RedisClient

    @Before
    fun setUp() {
        debouncerJobHandler.reset()
        jobPublisher.runJobs(shouldRunJobs = true)
        (redisClient as CountingRedisClient).reset()
    }

    @Test
    fun `jobs are debounced`() {
        val brandTokens = List(3) { Token.generate<BRAND>() }

        jobPublisher.publish(TestJob(setOf(brandTokens[0])))

        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>().single().tokens).containsExactly(brandTokens[0])
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(0)

        jobPublisher.publish(TestJob(setOf(brandTokens[0], brandTokens[1])))

        // New token is published immediately, old token is scheduled
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>().single().tokens).containsExactly(brandTokens[1])
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(1)

        jobPublisher.publish(TestJob(brandTokens.toSet()))

        // brandTokens[2] is published immediately, brandTokens[1] is scheduled, brandTokens[0] is ignored since it's already scheduled
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>().single().tokens).containsExactly(brandTokens[2])
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(2)

        clock.advance(5, TimeUnit.MINUTES)

        jobPublisher.processDelayedJobs()

        // Queued jobs are processed
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>().map { it.tokens })
            .containsExactlyInAnyOrder(setOf(brandTokens[0]), setOf(brandTokens[1]))
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(0)
    }

    @Test
    fun `debounce period can be overridden`() {
        val testJob = TestJob(setOf(Token.generate()))

        // Job is published immediately
        jobPublisher.publish(testJob)
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).hasSize(1)
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(0)

        // Job is scheduled, TTL is 5 minutes
        jobPublisher.publish(testJob)
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(1)

        debouncerJobHandler.debounceDuration = Duration.standardMinutes(10)
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // 5 minute TTL has passed, job is processed. The new debounce period doesn't take effect until the next job is queued
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).hasSize(1)
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(0)

        // Job is scheduled, TTL is 10 minutes
        jobPublisher.publish(testJob)
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(1)

        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // Nothing is queued or processed since TTL is now 10 minutes
        jobPublisher.publish(testJob)
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(1)

        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // 10 minute TTL has passed, job is processed
        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).hasSize(1)
        assertThat(jobPublisher.delayedJobsInQueueCount<DebouncedTestJob>()).isEqualTo(0)
    }

    @Test
    fun `metrics are recorded`() {
        val brandTokens = List(3) { Token.generate<BRAND>() }

        jobPublisher.publish(TestJob(setOf(brandTokens[0])))
        assertThatDebouncedMetric(RunType.IMMEDIATE, null).hasCountOf(1)
        assertThatDebouncedMetric(RunType.SCHEDULED, null).recordedNoMetrics()
        assertThatDebouncedMetric(RunType.DROPPED, null).recordedNoMetrics()

        jobPublisher.publish(TestJob(setOf(brandTokens[0], brandTokens[1])))
        assertThatDebouncedMetric(RunType.IMMEDIATE, null).hasCountOf(2)
        assertThatDebouncedMetric(RunType.SCHEDULED, null).hasCountOf(1)
        assertThatDebouncedMetric(RunType.DROPPED, null).recordedNoMetrics()

        jobPublisher.publish(TestJob(brandTokens.toSet()))
        assertThatDebouncedMetric(RunType.IMMEDIATE, null).hasCountOf(3)
        assertThatDebouncedMetric(RunType.SCHEDULED, null).hasCountOf(2)
        assertThatDebouncedMetric(RunType.DROPPED, null).hasCountOf(1)
    }

    @Test
    fun `origin is included in metrics`() {
        val brandTokens = setOf(Token.generate<BRAND>())

        debouncerJobHandler.origin = "origin-1"
        jobPublisher.publish(TestJob(brandTokens))
        debouncerJobHandler.origin = "origin-2"
        jobPublisher.publish(TestJob(brandTokens))
        debouncerJobHandler.origin = "origin-3"
        jobPublisher.publish(TestJob(brandTokens))

        assertThatDebouncedMetric(RunType.IMMEDIATE, "origin-1").hasCountOf(1)
        assertThatDebouncedMetric(RunType.SCHEDULED, "origin-2").hasCountOf(1)
        assertThatDebouncedMetric(RunType.DROPPED, "origin-3").hasCountOf(1)
    }

    @Test
    fun `a debounce period of zero skips Redis entirely and runs immediately`() {
        debouncerJobHandler.debounceDuration = Duration.ZERO

        jobPublisher.publish(TestJob(setOf(Token.generate())))

        assertThat(jobPublisher.takePublishedJobs<DebouncedTestJob>()).hasSize(1)
        val countingRedisClient = redisClient as CountingRedisClient
        assertThat(countingRedisClient.setIfNotPresentCalls).isEqualTo(0)
        assertThat(countingRedisClient.setWithExpiryCalls).isEqualTo(0)
    }

    private fun assertThatDebouncedMetric(runType: RunType, origin: String?): MetricAssert.CounterAssert<DebouncedJobCountMetric, Long> {
        return assertThatMetric(DebouncedJobCountMetric).withLabels(
            DebouncedJobCountMetric.Labels.RUN_TYPE withValue runType,
            DebouncedJobCountMetric.Labels.HANDLER_CLASS withValue TestDebouncerJobHandler::class,
            DebouncedJobCountMetric.Labels.ORIGIN withValue origin,
        )
    }
}

private data class TestJob(val tokens: Set<Token<BRAND>>) : MqJob

private data class DebouncedTestJob(val tokens: Set<Token<BRAND>>) : MqJob

private class CountingRedisClient(private val delegate: RedisClient) : RedisClient by delegate {
    var setIfNotPresentCalls = 0
    var setWithExpiryCalls = 0

    override fun setIfNotPresent(key: RedisKey, value: String, expireMillis: Long): Boolean {
        setIfNotPresentCalls++
        return delegate.setIfNotPresent(key, value, expireMillis)
    }

    override fun setWithExpiry(key: RedisKey, value: String, expireMillis: Long): Boolean {
        setWithExpiryCalls++
        return delegate.setWithExpiry(key, value, expireMillis)
    }

    fun reset() {
        setIfNotPresentCalls = 0
        setWithExpiryCalls = 0
    }
}

private object CountingRedisClientModule : KAbstractModule() {
    override fun configure() {}

    @Provides
    @Singleton
    fun provideRedisClient(
        asyncRedisClient: AsyncRedisClient,
        syncWrapperRedisClientFactory: SyncWrapperRedisClient.Factory,
    ): RedisClient {
        return CountingRedisClient(syncWrapperRedisClientFactory.create(asyncRedisClient))
    }
}

@Singleton
@TagProductArea(ProductArea.JOBS)
private class TestDebouncerJobHandler @Inject constructor() : DebouncerJobHandler<TestJob, DebouncedTestJob, Token<BRAND>>() {
    var debounceDuration: Duration = Duration.standardMinutes(5)
    var origin: String? = null

    override fun getDebouncePeriod(): Duration = debounceDuration

    override fun getKeys(job: TestJob): Set<Token<BRAND>> = job.tokens

    override fun createDebouncedJobs(keys: Set<Token<BRAND>>, initialJob: TestJob): List<DebouncedTestJob> = listOf(DebouncedTestJob(keys))

    override fun getOrigin(job: TestJob): String? = origin

    fun reset() {
        debounceDuration = Duration.standardMinutes(5)
        origin = null
    }
}

@Singleton
@TagProductArea(ProductArea.JOBS)
private class NoopJobHandler @Inject constructor() : JobHandler<DebouncedTestJob> {
    override fun handle(job: DebouncedTestJob): JobRun = JobRun.done()
}

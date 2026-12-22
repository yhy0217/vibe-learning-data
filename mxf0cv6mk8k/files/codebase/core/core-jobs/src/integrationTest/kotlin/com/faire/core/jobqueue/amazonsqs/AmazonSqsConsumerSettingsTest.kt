package com.faire.core.jobqueue.amazonsqs

import com.faire.core.context.SettingsMementoContext
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.DbEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Id
import com.faire.settings.SettingsMementoFactory
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private class SettingTestJob(
    status: JobRun = JobRun.done(),
    x: Int = 0,
    sleep: Long = 0,
    entityId: Id<DbEntity>? = null,
) : TestJob(
    status = status,
    x = x,
    sleep = sleep,
    entityId = entityId,
)

@Singleton
@TagProductArea(ProductArea.JOBS)
internal class SettingTestJobHandler @Inject constructor(
    private val settingsMementoProvider: ActionScoped<SettingsMementoContext>,
) : JobHandler<TestJob> {
    override fun handle(job: TestJob): JobRun {
        // This proves that the contents of the memento that the job handler got isn't garbage by
        // comparing to a known good (the one in the test). In production, it is not expected that
        // the memento in a job consumer is the same as a memento that was captured during the job
        // production.

        assertThat(settingsMementoProvider.get().value!!.timestamp!!.toLong()).isEqualTo(job.sleep)
        return job.status
    }
}

private val PRIORITY_SETTING_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "setting-test",
    jobClass = SettingTestJob::class.java,
    handlerClass = SettingTestJobHandler::class.java,
    messageDelayMillis = 1L,
)

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerSettingsTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutWriteModeModule()
        .overrideSettingsModule(TestSettingsMementoModule)
        .extraModules(
            AmazonSqsConsumerTestModule(
                jobConfig = PRIORITY_SETTING_JOB_CONFIG,
                settingsModule = null,
            ),
        )
        .build()

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var jobHandler: SettingTestJobHandler

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var settingsMementoFactory: SettingsMementoFactory

    private lateinit var consumer: AmazonSqsConsumer
    private lateinit var queueUrl: String

    @Before
    fun setup() {
        amazonSqsInitializer.createQueues("test", "test")
        queueUrl = PRIORITY_SETTING_JOB_CONFIG.queueUrl!!
        consumer = consumerFactory.get(PRIORITY_SETTING_JOB_CONFIG, jobHandler.asProvider())
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
    }

    @After
    fun tearDown() {
        PRIORITY_SETTING_JOB_CONFIG.queueUrl = null
        PRIORITY_SETTING_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `consumer read expected value from memento`() {
        val memento = settingsMementoFactory.getCurrent()

        jobPublisher.publish(SettingTestJob(sleep = memento.timestamp!!.toLong()))

        val messages = consumer.receiveMessages()
        assertThat(consumer.handleMessage(messages.single(), clock.createStopwatch()).succeeded).isTrue()
    }
}

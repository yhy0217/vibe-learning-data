package com.faire.core.event

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.AllJobHandlers
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumerTester
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.ForSqsConsumers
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private val ENTITY_CHANGED_EVENT_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "entity-changed-event",
    jobClass = EntityChangedEventJob::class.java,
    handlerClass = EntityChangedEventJobHandler::class.java,
    messageDelayMillis = 1L,
    maximumAgeOfOldestJobSeconds = 100,
    jobHandlerProvidesOwnTransactionalGuarantee = true,
)

@TagProductArea(ProductArea.EVENTS)
internal class EntityChangedEventJobSqsConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .extraModules(
            TestEventsModule(),
            RealEventPublisherModule(),
            AmazonSqsTestModule(
                useDirectExecutor = false,
                testJobConfigs = listOf(ENTITY_CHANGED_EVENT_JOB_CONFIG),
            ),
            DefaultSettingsModule(),
            DatabaseSelectorModule(),
            NoopStringTranslatorModule,
            NoopLeaseModule,
            NoopTicketedJobsModule,
            TestSessionDataProviderForJobsModule,
            TestTracerModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var consumerTester: AmazonSqsConsumerTester

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    @field:ForSqsConsumers
    private lateinit var allJobHandlers: AllJobHandlers

    @Inject
    private lateinit var clock: TestClock

    @Before
    fun setup() {
        consumerTester.createQueues()
    }

    @After
    fun tearDown() {
        ENTITY_CHANGED_EVENT_JOB_CONFIG.queueUrl = null
        ENTITY_CHANGED_EVENT_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `publish then consume EntityChangedEventJob through AmazonSqsConsumer`() {
        jobPublisher.publish(
            EntityChangedEventJob(
                entityDescriptors = setOf(),
                entityTableName = "fake_table",
                entityChangedAt = clock.currentDateTime(),
            ),
        )

        val handled = consumerTester.handleNextPublishedJob(
            ENTITY_CHANGED_EVENT_JOB_CONFIG,
            allJobHandlers[ENTITY_CHANGED_EVENT_JOB_CONFIG.queueName],
        )
        assertThat(handled).isEqualTo(1)
    }
}

package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class BatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            ReplicatedEntityMigratingEventTestModule,
            StreamEventDispatcherModule(),
            object : KAbstractModule() {
                override fun configure() {
                    install(BatchEventConsumerModule.create<TestConfigurableBatchReplicatedEntityEventConsumer>())
                    install(BatchEventConsumerModule.create<TestRawBatchReplicatedEntityEventConsumer>())
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var configurableBatchReplicatedEntityEventConsumer:
        TestConfigurableBatchReplicatedEntityEventConsumer

    @Inject
    private lateinit var rawBatchReplicatedEntityEventConsumer: TestRawBatchReplicatedEntityEventConsumer

    @Inject
    private lateinit var factory: BatchEventStreamConsumerDirector.Factory

    @Inject
    private lateinit var multiRegionEventConsumerHelperFactory: MultiRegionEventConsumerHelper.Factory

    @Inject
    private lateinit var eventConsumptionMetricsDirectorFactory: EventConsumptionMetricsDirector.Factory

    @Inject
    private lateinit var eventConsumerConfigs: EventConsumerConfigs

    private val retriedWrappers = mutableListOf<EventWrapper<*>>()

    private val recordingRetryHandler = object : EventRetryStrategy {
        override fun retryForDeserializationFailure(
            eventWrapperBase64: String,
            headers: Map<String, ByteArray>,
        ) = Unit

        override fun <E : Event> retryForConsumptionFailure(
            eventWrapper: EventWrapper<E>,
            consumerName: String,
        ) {
            retriedWrappers.add(eventWrapper)
        }
    }

    @Before
    fun setUp() {
        configurableBatchReplicatedEntityEventConsumer.reset()
        rawBatchReplicatedEntityEventConsumer.reset()
        retriedWrappers.clear()
    }

    @Test
    fun `collapse filters by preFilter, shouldConsume, and emittingService and picks max version per entity key`() {
        val preFilteredToken = Token.generate<TEST_TYPE>()
        val shouldNotConsumeToken = Token.generate<TEST_TYPE>()
        val ownServiceToken = Token.generate<TEST_TYPE>()
        val firstWinnerToken = Token.generate<TEST_TYPE>()
        val secondWinnerToken = Token.generate<TEST_TYPE>()

        configurableBatchReplicatedEntityEventConsumer.preFilterPredicate = { it.token != preFilteredToken }
        configurableBatchReplicatedEntityEventConsumer.shouldConsumePredicate = { it.token != shouldNotConsumeToken }

        val firstWinnerOlder = TestMigratingPublishableEntityEvent(
            name = "first-older",
            active = true,
            country = Country.GBR,
            token = firstWinnerToken,
            version = 2,
            emittingService = ServiceName("other-service"),
        )
        val firstWinnerNewer = TestMigratingPublishableEntityEvent(
            name = "first-newer",
            active = true,
            country = Country.USA,
            token = firstWinnerToken,
            version = 5,
            emittingService = ServiceName("other-service"),
        )
        val secondWinner = TestMigratingPublishableEntityEvent(
            name = "second",
            active = true,
            country = Country.FRA,
            token = secondWinnerToken,
            version = 3,
            emittingService = ServiceName("other-service"),
        )
        val droppedByPreFilter = TestMigratingPublishableEntityEvent(
            name = "dropped-prefilter",
            active = true,
            country = Country.DEU,
            token = preFilteredToken,
            version = 4,
            emittingService = ServiceName("other-service"),
        )
        val droppedByShouldConsume = TestMigratingPublishableEntityEvent(
            name = "dropped-should-consume",
            active = true,
            country = Country.DEU,
            token = shouldNotConsumeToken,
            version = 4,
            emittingService = ServiceName("other-service"),
        )
        val droppedByOwnService = TestMigratingPublishableEntityEvent(
            name = "dropped-own-service",
            active = true,
            country = Country.DEU,
            token = ownServiceToken,
            version = 4,
            emittingService = ServiceName("test"),
        )

        configurableBatchReplicatedEntityEventConsumer.consumeBatch(
            listOf(
                droppedByPreFilter,
                droppedByShouldConsume,
                droppedByOwnService,
                firstWinnerOlder,
                firstWinnerNewer,
                secondWinner,
            ),
        )

        assertThat(configurableBatchReplicatedEntityEventConsumer.beforeUpdateWinners).containsExactly(firstWinnerNewer, secondWinner)
        assertThat(configurableBatchReplicatedEntityEventConsumer.afterCommitWinners).containsExactly(firstWinnerNewer, secondWinner)

        transactor.callReplicaReadOnly { session ->
            val entities = session.createYawnCriteria(DbTestMigratingPublishableEntityTable).list()
            assertThat(entities.map { it.token }).containsExactlyInAnyOrder(firstWinnerToken, secondWinnerToken)

            val firstEntity = entities.single { it.token == firstWinnerToken }
            assertThat(firstEntity.country).isEqualTo(Country.USA)
            assertThat(firstEntity.sourceVersion).isEqualTo(5)

            val secondEntity = entities.single { it.token == secondWinnerToken }
            assertThat(secondEntity.country).isEqualTo(Country.FRA)
            assertThat(secondEntity.sourceVersion).isEqualTo(3)
        }
    }

    @Test
    fun `custom pickWinner overrides default max version selection`() {
        val entityToken = Token.generate<TEST_TYPE>()
        configurableBatchReplicatedEntityEventConsumer.customWinnerSelector = { events -> events.minBy { it.version } }

        val lowerVersionEvent = TestMigratingPublishableEntityEvent(
            name = "lower-version",
            active = true,
            country = Country.GBR,
            token = entityToken,
            version = 2,
            emittingService = ServiceName("other-service"),
        )
        val higherVersionEvent = TestMigratingPublishableEntityEvent(
            name = "higher-version",
            active = true,
            country = Country.USA,
            token = entityToken,
            version = 5,
            emittingService = ServiceName("other-service"),
        )

        configurableBatchReplicatedEntityEventConsumer.consumeBatch(listOf(higherVersionEvent, lowerVersionEvent))

        assertThat(configurableBatchReplicatedEntityEventConsumer.beforeUpdateWinners).containsExactly(lowerVersionEvent)
        assertThat(configurableBatchReplicatedEntityEventConsumer.afterCommitWinners).containsExactly(lowerVersionEvent)

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbTestMigratingPublishableEntityTable) { table ->
                addEq(table.token, entityToken)
            }.uniqueResult()!!
            assertThat(entity.country).isEqualTo(Country.GBR)
            assertThat(entity.sourceVersion).isEqualTo(2)
        }
    }

    @Test
    fun `hooks run in order preFilter then beforeUpdate then transaction then afterCommit`() {
        val entityToken = Token.generate<TEST_TYPE>()
        val event = TestMigratingPublishableEntityEvent(
            name = "hook-order",
            active = true,
            country = Country.USA,
            token = entityToken,
            version = 1,
            emittingService = ServiceName("other-service"),
        )

        configurableBatchReplicatedEntityEventConsumer.consumeBatch(listOf(event))

        assertThat(configurableBatchReplicatedEntityEventConsumer.steps).containsExactly(
            "preFilter",
            "beforeUpdate",
            "transaction",
            "afterCommit",
        )
    }

    @Test
    fun `afterCommit does not run when transaction throws and director retries only collapsed winners`() {
        val firstToken = Token.generate<TEST_TYPE>()
        val secondToken = Token.generate<TEST_TYPE>()
        val olderWrapper = createWrapper(
            TestMigratingPublishableEntityEvent(
                name = "older",
                active = true,
                country = Country.GBR,
                token = firstToken,
                version = 2,
                emittingService = ServiceName("other-service"),
            ),
        )
        val newerWrapper = createWrapper(
            TestMigratingPublishableEntityEvent(
                name = "newer",
                active = true,
                country = Country.USA,
                token = firstToken,
                version = 4,
                emittingService = ServiceName("other-service"),
            ),
        )
        val secondTokenWrapper = createWrapper(
            TestMigratingPublishableEntityEvent(
                name = "second",
                active = true,
                country = Country.FRA,
                token = secondToken,
                version = 1,
                emittingService = ServiceName("other-service"),
            ),
        )

        configurableBatchReplicatedEntityEventConsumer.failInTransaction = true
        val director = createDirector(configurableBatchReplicatedEntityEventConsumer)

        val result = director.consumeBatch(
            consumer = configurableBatchReplicatedEntityEventConsumer,
            wrappers = listOf(olderWrapper, newerWrapper, secondTokenWrapper),
        )

        assertThat(result).isFalse()
        assertThat(configurableBatchReplicatedEntityEventConsumer.steps).containsExactly(
            "preFilter",
            "beforeUpdate",
            "transaction",
        )
        assertThat(configurableBatchReplicatedEntityEventConsumer.afterCommitWinners).isEmpty()
        assertThat(retriedWrappers).containsExactly(newerWrapper, secondTokenWrapper)
    }

    @Test
    fun `RawBatchReplicatedEntityEventConsumer retries every event when consumption fails`() {
        val entityToken = Token.generate<TEST_TYPE>()
        val olderWrapper = createWrapper(
            TestMigratingPublishableEntityEvent(
                name = "older",
                active = true,
                country = Country.GBR,
                token = entityToken,
                version = 2,
                emittingService = ServiceName("other-service"),
            ),
        )
        val newerWrapper = createWrapper(
            TestMigratingPublishableEntityEvent(
                name = "newer",
                active = true,
                country = Country.USA,
                token = entityToken,
                version = 4,
                emittingService = ServiceName("other-service"),
            ),
        )
        val ownServiceWrapper = createWrapper(
            TestMigratingPublishableEntityEvent(
                name = "own-service",
                active = true,
                country = Country.FRA,
                token = Token.generate(),
                version = 1,
                emittingService = ServiceName("test"),
            ),
        )

        rawBatchReplicatedEntityEventConsumer.failInTransaction = true
        val director = createDirector(rawBatchReplicatedEntityEventConsumer)

        val result = director.consumeBatch(
            consumer = rawBatchReplicatedEntityEventConsumer,
            wrappers = listOf(olderWrapper, newerWrapper, ownServiceWrapper),
        )

        assertThat(result).isFalse()
        assertThat(retriedWrappers).containsExactly(olderWrapper, newerWrapper, ownServiceWrapper)
    }

    private fun BatchEventStreamConsumerDirector.consumeBatch(
        consumer: BatchEventConsumer<TestMigratingPublishableEntityEvent>,
        wrappers: List<EventWrapper<Event>>,
    ): Boolean = consumeBatch(
        consumerProvider = consumer.getProvider<BatchEventConsumer<Event>>(),
        publisher = "other-service",
        publisherRegion = "other-region",
        wrappers = wrappers,
        logMetadata = mapOf(),
    )

    private fun createDirector(
        consumer: BatchEventConsumer<TestMigratingPublishableEntityEvent>,
    ): BatchEventStreamConsumerDirector {
        val streamName = StreamName("test-migrating-publishable-entities")
        val consumerProviders = EventStreamConsumerProviders.of(
            streamName = streamName,
            eventConsumerConfigs = eventConsumerConfigs,
            singleEventConsumers = setOf(),
            batchEventConsumers = setOf(consumer),
        )
        return factory.create(
            consumerProviders = consumerProviders,
            multiRegionEventConsumerHelper = multiRegionEventConsumerHelperFactory.create(streamName),
            eventConsumptionMetricsDirector = eventConsumptionMetricsDirectorFactory.create(
                consumerProviders = consumerProviders,
                streamId = "test-stream",
            ),
            retryHandler = recordingRetryHandler,
        )
    }

    private fun createWrapper(
        event: TestMigratingPublishableEntityEvent,
    ): EventWrapper<Event> = EventWrapper(
        event = event,
        published_at = clock.currentDateTime(),
        dispatched_at = clock.currentDateTime(),
        root_operation_id = null,
        root_operation_type = null,
        publisher = "other-service",
        publisher_region = null,
    )
}

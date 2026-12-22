package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM_NAME
import com.faire.core.event.metrics.OtherRegionEventSleepCountMetric
import com.faire.core.event.metrics.OtherRegionEventSleepDurationMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.Clock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class MultiRegionEventConsumerHelperTest {

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            StreamEventDispatcherModule(),
            EventEmptyMapBindingsModule,
            MultiRegionTestEventConsumersModule,
        )
        .build()

    @Inject
    private lateinit var factory: MultiRegionEventConsumerHelper.Factory

    @Inject
    private lateinit var awsRegionProvider: Provider<AwsRegion>

    @Inject
    private lateinit var allRegionsEventConsumer: AllRegionsEventConsumer

    @Inject
    private lateinit var sameRegionEventConsumer: SameRegionEventConsumer

    @Inject
    private lateinit var primaryRegionEventConsumer: PrimaryRegionEventConsumer

    @Inject
    private lateinit var eventConsumerWithDefaultMultiRegionStrategy: EventConsumerWithDefaultMultiRegionStrategy

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var helper: MultiRegionEventConsumerHelper

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(
            EventSettings.MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS,
            5_000L,
        )

        helper = factory.create(TEST_EVENT_STREAM_NAME)
    }

    @Test
    fun `CONSUME_IN_ALL_REGIONS strategy will allow all events`() {
        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val wrapperFromSameRegion = createWrapper(eventFromSameRegion, awsRegionProvider.get().region)
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")
        val wrapperFromAnotherRegion = createWrapper(eventFromAnotherRegion, "test-region")

        val eventWrappers = listOf(wrapperFromSameRegion, wrapperFromAnotherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = allRegionsEventConsumer.getProvider<EventConsumer<*>>(),
        )

        assertThat(filteredWrappers).containsExactlyElementsOf(eventWrappers)
    }

    @Test
    fun `CONSUME_IN_SAME_REGION strategy will only filter only events from the same region`() {
        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val wrapperFromSameRegion = createWrapper(eventFromSameRegion, awsRegionProvider.get().region)
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")
        val wrapperFromAnotherRegion = createWrapper(eventFromAnotherRegion, "test-region")

        val eventWrappers = listOf(wrapperFromSameRegion, wrapperFromAnotherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = sameRegionEventConsumer.getProvider<EventConsumer<*>>(),
        )

        assertThat(filteredWrappers).containsExactly(wrapperFromSameRegion)
    }

    @Test
    fun `EventConsumerWithDefaultMultiRegionStrategy inherits CONSUME_IN_SAME_REGION strategy from parent`() {
        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val wrapperFromSameRegion = createWrapper(eventFromSameRegion, awsRegionProvider.get().region)
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")
        val wrapperFromAnotherRegion = createWrapper(eventFromAnotherRegion, "test-region")

        val eventWrappers = listOf(wrapperFromSameRegion, wrapperFromAnotherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = eventConsumerWithDefaultMultiRegionStrategy.getProvider<EventConsumer<*>>(),
        )

        assertThat(filteredWrappers).containsExactly(wrapperFromSameRegion)
    }

    @Test
    fun `CONSUME_IN_PRIMARY_REGION strategy will filter all events when it's in the primary region`() {
        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val wrapperFromSameRegion = createWrapper(eventFromSameRegion, awsRegionProvider.get().region)
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")
        val wrapperFromAnotherRegion = createWrapper(eventFromAnotherRegion, "test-region")

        val eventWrappers = listOf(wrapperFromSameRegion, wrapperFromAnotherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = primaryRegionEventConsumer.getProvider<EventConsumer<*>>(),
        )

        assertThat(filteredWrappers).containsExactlyElementsOf(eventWrappers)
    }

    @Test
    fun `CONSUME_IN_PRIMARY_REGION strategy will allow no events when it's not in the primary region`() {
        configVars.overrideConfigValue(CoreConfigKey.PRIMARY_AWS_REGION, "region-a")
        configVars.overrideConfigValue(CoreConfigKey.AWS_REGION, "region-b")

        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val wrapperFromSameRegion = createWrapper(eventFromSameRegion, awsRegionProvider.get().region)
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")
        val wrapperFromAnotherRegion = createWrapper(eventFromAnotherRegion, "test-region")

        val eventWrappers = listOf(wrapperFromSameRegion, wrapperFromAnotherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = primaryRegionEventConsumer.getProvider<EventConsumer<*>>(),
        )
        assertThat(filteredWrappers).isEmpty()
    }

    @Test
    fun `CONSUME_IN_OTHER_REGIONS strategy will allow dispatch events from other regions`() {
        val eventFromSameRegion = TestEvent("eventFromSameRegion")
        val wrapperFromSameRegion = createWrapper(eventFromSameRegion, awsRegionProvider.get().region)
        val eventFromAnotherRegion = TestEvent("eventFromAnotherRegion")
        val wrapperFromAnotherRegion = createWrapper(eventFromAnotherRegion, "test-region")

        val eventWrappers = listOf(wrapperFromSameRegion, wrapperFromAnotherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = primaryRegionEventConsumer.getProvider<EventConsumer<*>>(),
        )
        assertThat(filteredWrappers).containsExactlyElementsOf(eventWrappers)
    }

    @Test
    fun `events without publisher region will always be dispatched, regardless of the multi-region strategy`() {
        val eventWithoutPublisherRegion = TestEvent("eventWithoutPublisherRegion")
        val wrapperWithoutPublisherRegion = createWrapper(eventWithoutPublisherRegion)

        val eventWrappers = listOf(wrapperWithoutPublisherRegion)

        val filteredWrappers = helper.filterEventWrappersForMultiRegion(
            wrappers = eventWrappers,
            consumerProvider = primaryRegionEventConsumer.getProvider<EventConsumer<*>>(),
        )
        assertThat(filteredWrappers).containsExactlyElementsOf(eventWrappers)
    }

    @Test
    fun `should only sleep when event originates from another region`() {
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(event)

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `should not sleep when consuming other region event when ENABLE_DELAYING_OTHER_REGION_EVENT_CONSUMPTION is false`() {
        settingsMutator.writeSingleValue(
            EventSettings.ENABLE_DELAYING_OTHER_REGION_EVENT_CONSUMPTION,
            false,
        )
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(event)

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `should not sleep if event doesn't have a publisher region`() {
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(event)

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    // TODO (Adriel-M): Remove this test once dispatchedAt is not null
    @Test
    fun `should not sleep if event doesn't have a dispatchedAt time`() {
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(event, publisherRegion = "other-region", dispatchedAt = null)

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `should sleep during single other region consumption when not enough time has passed`() {
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(
            event = event,
            publisherRegion = "other-region",
            dispatchedAt = clock.currentDateTime().minusSeconds(1),
        )

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        // only 4 seconds because event was dispatched 1 second in the past
        assertThat(clock.currentDateTime()).isEqualTo(now.plusSeconds(4))
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withLabels(
                OtherRegionEventSleepCountMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasCountOf(1)
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withLabels(
                OtherRegionEventSleepDurationMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasSumValueOf(4_000L)
    }

    @Test
    fun `should not sleep during single other region event consumption when past minimum time to process`() {
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(
            event = event,
            publisherRegion = "other-region",

            // event was dispatched 10s ago
            dispatchedAt = now.minusSeconds(10),
        )

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        assertThat(clock.currentDateTime()).isEqualTo(now)
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `should cap out sleep times during other region event consumption if the received dispatched time is in the future of consumer system time`() {
        val now = clock.currentDateTime()

        val event = TestEvent("event")
        val wrapper = createWrapper(
            event = event,
            publisherRegion = "other-region",

            // the event received has a dispatch time in the future
            dispatchedAt = clock.currentDateTime().plusMinutes(1),
        )

        helper.maybeSleepWhenConsumingOtherRegionEvent(wrapper)

        assertThat(clock.currentDateTime()).isEqualTo(now.plusMillis(5000))
        assertThatMetric(OtherRegionEventSleepCountMetric)
            .withLabels(
                OtherRegionEventSleepCountMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasCountOf(1)
        assertThatMetric(OtherRegionEventSleepDurationMetric)
            .withLabels(
                OtherRegionEventSleepDurationMetric.Labels.STREAM_NAME withValue "test-event",
            )
            .hasSumValueOf(5_000L)
    }

    private fun createWrapper(
        event: Event,
        publisherRegion: String? = null,
        dispatchedAt: DateTime? = clock.currentDateTime(),
    ): EventWrapper<Event> = EventWrapper(
        event = event,
        published_at = clock.currentDateTime(),
        dispatched_at = dispatchedAt,
        root_operation_id = null,
        root_operation_type = null,
        publisher = null,
        publisher_region = publisherRegion,
    )
}

package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.event.EventSettings.ENABLE_DELAYING_OTHER_REGION_EVENT_CONSUMPTION
import com.faire.core.event.EventSettings.MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS
import com.faire.core.event.metrics.OtherRegionEventSleepCountMetric
import com.faire.core.event.metrics.OtherRegionEventSleepDurationMetric
import com.faire.core.time.Clock
import com.faire.settings.Settings
import com.google.inject.Provider
import com.google.inject.assistedinject.Assisted
import jakarta.inject.Inject
import kotlin.math.max

/**
 * Provides filtering and mechanics to help with consumption of multi-regional events.
 */
internal class MultiRegionEventConsumerHelper @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val awsRegionProvider: Provider<AwsRegion>,
    private val consumerConfigs: EventConsumerConfigs,
    @Assisted private val streamName: StreamName,
) {
    fun filterEventWrappersForMultiRegion(
        wrappers: Collection<EventWrapper<Event>>,
        consumerProvider: EventConsumerProvider<*>,
    ): List<EventWrapper<Event>> {
        val multiRegionStrategy = consumerConfigs.get(consumerProvider.consumerTypeLiteral).multiRegionStrategy
        return wrappers.filter { wrapper ->
            // always dispatch the event if we don't know the publisher region
            if (wrapper.publisher_region == null) return@filter true

            when (multiRegionStrategy) {
                MultiRegionStrategy.CONSUME_IN_ALL_REGIONS -> true
                MultiRegionStrategy.CONSUME_IN_SAME_REGION -> isEventInSameRegion(wrapper)
                MultiRegionStrategy.CONSUME_IN_OTHER_REGIONS -> !isEventInSameRegion(wrapper)
                MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION -> awsRegionProvider.get().isPrimaryRegion
            }
        }
    }

    fun maybeSleepWhenConsumingOtherRegionEvent(eventWrapper: EventWrapper<*>) {
        val dispatchedAt = eventWrapper.dispatched_at ?: return
        if (eventWrapper.publisher_region == null) return
        if (isEventInSameRegion(eventWrapper)) return

        if (!settings.get(ENABLE_DELAYING_OTHER_REGION_EVENT_CONSUMPTION)) return

        val maxExtraTimeToSleep = settings.get(MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS)

        // Use a max of 0 just in case the dispatched time is in the future
        val extraTimeToSleep = maxExtraTimeToSleep - max(0, clock.currentTimeMillis() - dispatchedAt.millis)

        if (extraTimeToSleep > 0L) {
            OtherRegionEventSleepDurationMetric.record(
                extraTimeToSleep,
                OtherRegionEventSleepDurationMetric.Labels.STREAM_NAME withValue streamName.streamName,
            )
            OtherRegionEventSleepCountMetric.increment(
                OtherRegionEventSleepCountMetric.Labels.STREAM_NAME withValue streamName.streamName,
            )
            clock.sleep(extraTimeToSleep)
        }
    }

    private fun isEventInSameRegion(eventWrapper: EventWrapper<*>): Boolean {
        return eventWrapper.publisher_region == awsRegionProvider.get().region
    }

    internal interface Factory {
        fun create(streamName: StreamName): MultiRegionEventConsumerHelper
    }
}

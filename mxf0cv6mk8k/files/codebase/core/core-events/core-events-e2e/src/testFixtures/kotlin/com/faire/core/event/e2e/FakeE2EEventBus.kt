package com.faire.core.event.e2e

import com.faire.common.test.ResettableFake
import com.faire.core.event.Event
import com.faire.core.event.EventWrapper
import com.faire.core.event.StreamName
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.atomic.AtomicLong

@Singleton
internal class FakeE2EEventBus @Inject constructor() : E2EEventBus, ResettableFake {
    val publishAllEventsCounter = AtomicLong(0)

    override fun publishBufferedEventsForStreams() {
        publishAllEventsCounter.getAndIncrement()
    }

    override fun <E : Event> publish(streamName: StreamName, eventWrapper: EventWrapper<E>) = Unit

    override fun <E : Event> publishBatch(streamName: StreamName, eventWrappers: List<EventWrapper<E>>) = Unit

    override fun reset() {
        publishAllEventsCounter.set(0)
    }
}

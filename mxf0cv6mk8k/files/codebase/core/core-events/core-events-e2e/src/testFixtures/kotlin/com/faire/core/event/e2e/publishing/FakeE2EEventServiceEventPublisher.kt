package com.faire.core.event.e2e.publishing

import com.faire.common.test.ResettableFake
import com.faire.core.event.EventWrapper
import com.faire.core.event.StreamName
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch

@Singleton
internal class FakeE2EEventServiceEventPublisher @Inject constructor() :
    E2EEventServiceEventPublisher,
    ResettableFake {
    private val publishedEventsMap = ConcurrentHashMap<StreamName, ConcurrentLinkedQueue<List<EventWrapper<*>>>>()

    val publishedEvents: Map<StreamName, List<EventWrapper<*>>>
        get() {
            return publishedEventsMap.mapValues { it.value.flatten() }
        }

    val publishedBatches: Map<StreamName, List<List<EventWrapper<*>>>>
        get() {
            return publishedEventsMap.mapValues { it.value.toList() }
        }

    @Volatile
    var publishedEventsLatch = CountDownLatch(1)

    override fun publishEvents(streamName: StreamName, eventWrappers: List<EventWrapper<*>>) {
        if (eventWrappers.isEmpty()) return

        publishedEventsLatch.countDown()

        publishedEventsMap.computeIfAbsent(streamName) { ConcurrentLinkedQueue() }.add(eventWrappers)
    }

    override fun reset() {
        publishedEventsMap.clear()
        publishedEventsLatch = CountDownLatch(1)
    }
}

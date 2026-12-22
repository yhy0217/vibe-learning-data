package com.faire.core.event.e2e

import com.faire.core.env.ConfigVars
import com.faire.core.event.Event
import com.faire.core.event.EventBus
import com.faire.core.event.EventWrapper
import com.faire.core.event.StreamName
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_BUFFER_DELAY_MILLIS
import com.faire.core.event.e2e.publishing.E2EEventServiceEventPublisher
import com.faire.core.inject.ActionScoper
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

@Singleton
internal class RealE2EEventBus @Inject constructor(
    private val actionScoper: ActionScoper,
    @ForE2EEventBus private val bufferPublishingExecutorService: ScheduledExecutorService,
    private val configVars: ConfigVars,
    private val eventPublisher: E2EEventServiceEventPublisher,
    private val e2EEventBuffer: E2EEventBuffer,
) : EventBus, E2EEventBus {

    private val publishDelay: Duration
        get() = Duration.millis(configVars.getLong(E2E_EVENT_BUS_BUFFER_DELAY_MILLIS))

    override fun <E : Event> publish(streamName: StreamName, eventWrapper: EventWrapper<E>) {
        maybeSendEventsToPublisher(streamName, listOf(eventWrapper))
    }

    override fun <E : Event> publishBatch(streamName: StreamName, eventWrappers: List<EventWrapper<E>>) {
        maybeSendEventsToPublisher(streamName, eventWrappers)
    }

    override fun publishBufferedEventsForStreams() {
        for ((streamName, eventWrappers) in e2EEventBuffer.drainAll()) {
            eventPublisher.publishEvents(streamName, eventWrappers)
        }
    }

    private fun maybeSendEventsToPublisher(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<out Event>>,
    ) {
        if (!actionScoper.inScope()) {
            // If we are not in an action scope, we will immediately publish the events. This way, we know they will
            // always be published/consumed.
            eventPublisher.publishEvents(streamName, eventWrappers)
        } else {
            bufferEvents(streamName, eventWrappers)
        }
    }

    private fun bufferEvents(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<out Event>>,
    ) {
        val drainedEvents = e2EEventBuffer.bufferAndMaybeDrain(streamName, eventWrappers)
        eventPublisher.publishEvents(streamName, drainedEvents)

        // We schedule this as "fire and forget." There _will_ be cases where future publishes consume events early, this is
        // expected and wanted. We _want_ to publish events as fast as possible, but we also want to batch them to avoid
        // services doing excessive work.
        //
        // We never await these futures as we expect a call to [publishBufferedEventsForStreams] at the end of a scope to
        // ensure these publishes are awaited.
        bufferPublishingExecutorService.schedule(
            {
                val streamEventWrappers = e2EEventBuffer.maybeDrain(streamName)
                eventPublisher.publishEvents(streamName, streamEventWrappers)
            },
            publishDelay.millis,
            TimeUnit.MILLISECONDS,
        )
    }
}

package com.faire.core.event.e2e

import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.event.StreamName
import com.faire.core.event.e2e.TestE2EEvent.Companion.TEST_EVENT_STREAM

@EventStreamName(TEST_EVENT_STREAM)
internal data class TestE2EEvent(val id: String) : Event {
    override fun shardingKey(): String = TEST_EVENT_STREAM

    internal companion object {
        internal const val TEST_EVENT_STREAM = "test-event"
        internal val STREAM_NAME = StreamName(TEST_EVENT_STREAM)
    }
}

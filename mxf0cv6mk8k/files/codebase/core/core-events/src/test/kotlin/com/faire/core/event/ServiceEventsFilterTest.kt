package com.faire.core.event

import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class ServiceEventsFilterTest {
    private val nonMigratingTestEvent = object : Event {
        override fun shardingKey(): String = "test"
    }
    private val serviceName = ServiceName("test")

    @Test
    fun `when the given event is not a service event, shouldPublish returns true`() {
        assertThat(ServiceEventsFilter(serviceName).shouldPublish(nonMigratingTestEvent)).isTrue()
    }

    @Test
    fun `when the given event is a service event and the event source provider return true, shouldPublish returns true`() {
        assertThat(ServiceEventsFilter(serviceName).shouldPublish(ServiceTestEvent(owningServiceName = serviceName.serviceName))).isTrue()
    }

    @Test
    fun `when the given event is a service event and the event source provider returns false, shouldPublish returns false`() {
        assertThat(ServiceEventsFilter(serviceName).shouldPublish(ServiceTestEvent(owningServiceName = "foo"))).isFalse()
    }

    private data class ServiceTestEvent(
        override val owningServiceName: String,
    ) : ServiceEvent {
        override fun shardingKey(): String = "test"
    }
}

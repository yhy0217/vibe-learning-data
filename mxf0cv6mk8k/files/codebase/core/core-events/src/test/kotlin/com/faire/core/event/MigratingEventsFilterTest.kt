package com.faire.core.event

import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.EVENTS)
internal class MigratingEventsFilterTest {
    private val sourceProviders = mapOf<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>(
        MigratingTestEvent::class to TestEventSourceProvider,
    )

    private val nonMigratingTestEvent = object : Event {
        override fun shardingKey(): String = "test"
    }

    @Test
    fun `when the given event is not a migrating event, shouldPublish returns true`() {
        assertThat(MigratingEventsFilter(mapOf()).shouldPublish(nonMigratingTestEvent)).isTrue()
    }

    @Test
    fun `when the given event is a migrating event and there's no source provider for the event, shouldPublish returns true`() {
        assertThat(MigratingEventsFilter(mapOf()).shouldPublish(MigratingTestEvent(isSoT = false))).isTrue()
    }

    @Test
    fun `when the given event is a migrating event and the event source provider return true, shouldPublish returns true`() {
        assertThat(MigratingEventsFilter(sourceProviders).shouldPublish(MigratingTestEvent(isSoT = true))).isTrue()
    }

    @Test
    fun `when the given event is a migrating event and the event source provider returns false, shouldPublish returns false`() {
        assertThat(MigratingEventsFilter(sourceProviders).shouldPublish(MigratingTestEvent(isSoT = false))).isFalse()
    }

    private object TestEventSourceProvider : MultiSourceEventSourceProvider {
        override fun isPublisherPrimary(event: MigratingEvent): Boolean {
            return (event as? MigratingTestEvent)!!.isSoT
        }
    }

    private data class MigratingTestEvent(
        val isSoT: Boolean,
        override val emittingService: ServiceName? = null,
    ) : MigratingEvent {
        override fun shardingKey(): String = "test"
    }
}

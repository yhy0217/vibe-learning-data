package com.faire.core.event

import com.faire.api.isIllegalStateException
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntityModuleTest {
    @Test
    fun `resolve extracts event from direct implemented class`() {
        assertThat(resolveEventType(DirectImplementation::class.java))
            .isEqualTo(TestEvent::class.java)
    }

    @Test
    fun `resolve extracts event from indirect implementation via overridden method`() {
        assertThat(resolveEventType(IndirectImplementation::class.java))
            .isEqualTo(TestEvent::class.java)
    }

    @Test
    fun `resolve fails to extract event from double indirect implementation with no override`() {
        assertThatThrownBy { resolveEventType(DoubleIndirectionFails::class.java) }
            .isIllegalStateException()
            .hasMessageContainingAll(
                "Unable to compute published event type for ${DoubleIndirectionFails::class.java.name}",
                "Directly implement ${PublishableEntity::class.simpleName}<E>",
            )
    }

    private fun resolveEventType(entityClass: Class<*>): Class<out Event> {
        return PublishableEntityEventTypeResolver.resolve(
            entityClass = entityClass,
            publishableInterface = PublishableEntity::class.java,
            eventBound = Event::class.java,
        )
    }

    private interface DirectImplementation : PublishableEntity<TestEvent>

    private open class IndirectImplementation : DirectImplementation {
        override val version: Long = 0L

        override fun getEvent(wireAdapter: WireAdapter): TestEvent {
            throw NotImplementedError()
        }
    }

    private class DoubleIndirectionFails : IndirectImplementation()

    private data class TestEvent(
        val id: String,
    ) : Event {
        override fun shardingKey(): String = id
    }
}

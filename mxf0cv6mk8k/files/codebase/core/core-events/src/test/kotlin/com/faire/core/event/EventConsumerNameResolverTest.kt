package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Provider
import com.google.inject.TypeLiteral
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LEGACY_PACKAGE = "com.faire.legacy"

@TagProductArea(ProductArea.EVENTS)
internal class EventConsumerNameResolverTest {

    private val movedProvider = providerOf(::MovedConsumer)
    private val otherProvider = providerOf(::OtherConsumer)
    private val firstSharedProvider = providerOf { FirstNamespace.SharedNameConsumer() }
    private val secondSharedProvider = providerOf { SecondNamespace.SharedNameConsumer() }

    @Test
    fun `resolves provider whose class name equals the consumer name`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(movedProvider, otherProvider),
            consumerName = MovedConsumer::class.java.name,
        )

        assertThat(resolved).containsExactly(movedProvider)
    }

    @Test
    fun `falls back to the single provider with the same simple name when the package changed`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(movedProvider, otherProvider),
            consumerName = "$LEGACY_PACKAGE.MovedConsumer",
        )

        assertThat(resolved).containsExactly(movedProvider)
    }

    @Test
    fun `falls back to simple name for a legacy nested class name`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(movedProvider, otherProvider),
            consumerName = "$LEGACY_PACKAGE.LegacyHolder\$MovedConsumer",
        )

        assertThat(resolved).containsExactly(movedProvider)
    }

    @Test
    fun `prefers the exact class name over providers sharing the simple name`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(firstSharedProvider, secondSharedProvider),
            consumerName = FirstNamespace.SharedNameConsumer::class.java.name,
        )

        assertThat(resolved).containsExactly(firstSharedProvider)
    }

    @Test
    fun `resolves nothing when several consumer classes share the simple name`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(firstSharedProvider, secondSharedProvider),
            consumerName = "$LEGACY_PACKAGE.SharedNameConsumer",
        )

        assertThat(resolved).isEmpty()
    }

    @Test
    fun `resolves every provider of a single generic consumer class`() {
        val firstGeneric = EventConsumerProvider(
            consumerTypeLiteral = object : TypeLiteral<GenericConsumer<String>>() {},
            provider = Provider { GenericConsumer<String>() },
        )
        val secondGeneric = EventConsumerProvider(
            consumerTypeLiteral = object : TypeLiteral<GenericConsumer<Int>>() {},
            provider = Provider { GenericConsumer<Int>() },
        )

        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(firstGeneric, secondGeneric, otherProvider),
            consumerName = "$LEGACY_PACKAGE.GenericConsumer",
        )

        assertThat(resolved).containsExactly(firstGeneric, secondGeneric)
    }

    @Test
    fun `resolves nothing when no consumer matches`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(movedProvider, otherProvider),
            consumerName = "$LEGACY_PACKAGE.DeletedConsumer",
        )

        assertThat(resolved).isEmpty()
    }

    @Test
    fun `resolves nothing when the consumer name has no simple name`() {
        val resolved = EventConsumerNameResolver.resolve(
            providers = listOf(movedProvider, otherProvider),
            consumerName = "$LEGACY_PACKAGE.",
        )

        assertThat(resolved).isEmpty()
    }

    private inline fun <reified C : EventConsumer<*>> providerOf(
        noinline create: () -> C,
    ): EventConsumerProvider<C> {
        return EventConsumerProvider(
            consumerTypeLiteral = TypeLiteral.get(C::class.java),
            provider = Provider { create() },
        )
    }
}

private class MovedConsumer : BatchEventConsumer<Event> {
    override fun consumeBatch(events: List<Event>) = Unit
}

private class OtherConsumer : BatchEventConsumer<Event> {
    override fun consumeBatch(events: List<Event>) = Unit
}

private class GenericConsumer<T> : BatchEventConsumer<Event> {
    override fun consumeBatch(events: List<Event>) = Unit
}

private object FirstNamespace {
    class SharedNameConsumer : BatchEventConsumer<Event> {
        override fun consumeBatch(events: List<Event>) = Unit
    }
}

private object SecondNamespace {
    class SharedNameConsumer : BatchEventConsumer<Event> {
        override fun consumeBatch(events: List<Event>) = Unit
    }
}

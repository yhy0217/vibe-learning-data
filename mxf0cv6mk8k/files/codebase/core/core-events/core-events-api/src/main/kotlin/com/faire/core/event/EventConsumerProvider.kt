package com.faire.core.event

import com.google.inject.Provider
import com.google.inject.TypeLiteral
import java.util.Objects

/**
 * [Provider] implementation that captures the type of the consumer in [consumerTypeLiteral].
 */
class EventConsumerProvider<C : EventConsumer<*>>(
    val consumerTypeLiteral: TypeLiteral<C>,
    provider: Provider<C>,
) : Provider<C> by provider {
    @Suppress("UNCHECKED_CAST")
    val consumerType: Class<C> = consumerTypeLiteral.rawType as Class<C>

    /**
     * The [consumerTypeLiteral] provides uniqueness.
     */
    override fun hashCode(): Int {
        return Objects.hash(consumerTypeLiteral)
    }

    /**
     * The [consumerTypeLiteral] provides uniqueness.
     */
    override fun equals(other: Any?): Boolean {
        return other is EventConsumerProvider<*> && consumerTypeLiteral == other.consumerTypeLiteral
    }
}

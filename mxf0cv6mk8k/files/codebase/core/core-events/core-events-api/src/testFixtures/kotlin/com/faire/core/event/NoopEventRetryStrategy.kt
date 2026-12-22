package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.EVENTS)
object NoopEventRetryStrategy : EventRetryStrategy {
    override fun retryForDeserializationFailure(eventWrapperBase64: String, headers: Map<String, ByteArray>) = Unit

    override fun <E : Event> retryForConsumptionFailure(eventWrapper: EventWrapper<E>, consumerName: String) = Unit
}

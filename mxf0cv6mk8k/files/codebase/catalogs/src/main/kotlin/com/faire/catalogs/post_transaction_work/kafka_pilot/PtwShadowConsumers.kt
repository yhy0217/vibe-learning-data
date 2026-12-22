package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.COCKROACH_DB)
@Singleton
internal class PtwShadowAlphaConsumer @Inject constructor(
    private val observer: PtwShadowObserver,
) : BatchEventConsumer<PtwShadowAlphaEvent> {
    override fun consumeBatch(events: List<PtwShadowAlphaEvent>) = observer.record(Route.ALPHA, events)
}

@TagProductArea(ProductArea.COCKROACH_DB)
@Singleton
internal class PtwShadowBetaConsumer @Inject constructor(
    private val observer: PtwShadowObserver,
) : BatchEventConsumer<PtwShadowBetaEvent> {
    override fun consumeBatch(events: List<PtwShadowBetaEvent>) = observer.record(Route.BETA, events)
}

internal enum class Route { ALPHA, BETA }

package com.faire.carts.emulator

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FulfilledByFaireStatusType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * In-memory brand database, used by the carts service emulator.
 * Consumes BrandEvents and stores brand data for test fixtures.
 */
@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryCartBrandDb @Inject constructor() : SingleEventConsumer<BrandEvent> {

    private val brandEvents: MutableMap<Token<BRAND>, BrandEvent> = mutableMapOf()

    override fun consume(event: BrandEvent) {
        brandEvents[event.token] = event
    }

    fun getFulfilledByFaireStatus(brandToken: Token<BRAND>): FulfilledByFaireStatusType {
        return brandEvents[brandToken]?.fulfilledByFaireStatus
            ?: FulfilledByFaireStatusType.NOT_ENROLLED
    }

    fun getState(): MutableMap<Token<BRAND>, BrandEvent> = brandEvents

    fun setState(events: Map<Token<BRAND>, BrandEvent>) {
        brandEvents.clear()
        brandEvents.putAll(events)
    }
}

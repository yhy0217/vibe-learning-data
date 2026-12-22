package com.faire.carts.emulator

import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryBrandInvoiceDb @Inject constructor() : SingleEventConsumer<BrandInvoiceEvent> {

    private val brandInvoiceEvents: MutableMap<Token<CART>, BrandInvoiceEvent> = mutableMapOf()

    override fun consume(event: BrandInvoiceEvent) {
        brandInvoiceEvents[event.cartToken] = event
    }

    fun isCartForBrandInvoice(cartToken: Token<CART>): Boolean {
        return cartToken in brandInvoiceEvents
    }

    fun getState(): MutableMap<Token<CART>, BrandInvoiceEvent> = brandInvoiceEvents

    fun setState(events: Map<Token<CART>, BrandInvoiceEvent>) {
        brandInvoiceEvents.clear()
        brandInvoiceEvents.putAll(events)
    }
}

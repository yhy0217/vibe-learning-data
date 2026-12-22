package com.faire.catalogs.products

import com.faire.catalogs.products.purchasability.ProductInitialFirstPurchasableAtSetEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.State.FOR_SALE

private val PRODUCT_INITIAL_FIRST_PURCHASABLE_AT_EVENTS by
    eventIdentifier<Token<PRODUCT>, ProductInitialFirstPurchasableAtSetEvent>()

/**
 * Triggers the [ProductInitialFirstPurchasableAtSetEvent] if and only if the product is [FOR_SALE] and no previous
 * event has been triggered for this product.
 */
fun ServiceEventFixture.maybeTriggerProductFirstPurchasableAt(
    productToken: Token<PRODUCT>,
): ProductInitialFirstPurchasableAtSetEvent? {
    val existingEvent = getEventOrNull(PRODUCT_INITIAL_FIRST_PURCHASABLE_AT_EVENTS, productToken)
    if (existingEvent != null) {
        return existingEvent
    }

    val productEvent = singleProductOrNull(productToken) ?: return null

    // If the product is not `FOR_SALE`, don't trigger first purchasable at.
    if (productEvent.state != FOR_SALE || productEvent.lifecycleState == DRAFT) return null

    return createEvent(PRODUCT_INITIAL_FIRST_PURCHASABLE_AT_EVENTS, productToken) {
        ProductInitialFirstPurchasableAtSetEvent(
            token = productToken,
            version = productEvent.version,
            brandToken = productEvent.brandToken,
            firstPurchasableAt = productEvent.firstPurchasableAt ?: clock.currentDateTime(),
        )
    }
}

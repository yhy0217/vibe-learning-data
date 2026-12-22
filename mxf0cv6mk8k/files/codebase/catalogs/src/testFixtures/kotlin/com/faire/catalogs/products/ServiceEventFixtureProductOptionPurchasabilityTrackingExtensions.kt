@file:TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private val PRODUCT_OPTION_PURCHASABILITY_TRACKING_EVENTS
    by eventIdentifier<Token<PRODUCT_OPTION>, ProductOptionPurchasabilityTrackingEvent>()

fun ServiceEventFixture.createProductOptionPurchasabilityTracking(
    productOptionToken: Token<PRODUCT_OPTION>,
    version: Long = 1L,
    lastBecameUnpurchasableAt: DateTime? = clock.currentDateTime(),
    lastBecamePurchasableAt: DateTime? = null,
): ProductOptionPurchasabilityTrackingEvent {
    return createEvent(PRODUCT_OPTION_PURCHASABILITY_TRACKING_EVENTS, productOptionToken) {
        ProductOptionPurchasabilityTrackingEvent(
            version = version,
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
            lastBecamePurchasableAt = lastBecamePurchasableAt,
        )
    }
}

fun ServiceEventFixture.updateProductOptionPurchasabilityTracking(
    productOptionToken: Token<PRODUCT_OPTION>,
    eventModifier: (ProductOptionPurchasabilityTrackingEvent) -> ProductOptionPurchasabilityTrackingEvent,
): ProductOptionPurchasabilityTrackingEvent =
    updateEvent(PRODUCT_OPTION_PURCHASABILITY_TRACKING_EVENTS, productOptionToken, eventModifier)

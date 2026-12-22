@file:TagProductArea(ProductArea.RETAILER_BACKORDERS)

package com.faire.catalogs.products

import com.faire.catalogs.client.events.BackorderProductOptionsEvent
import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private val BACKORDER_PRODUCT_OPTIONS by eventIdentifier<String, BackorderProductOptionsEvent>()
private val DISCONTINUE_PRODUCT_OPTIONS by eventIdentifier<String, DiscontinueProductOptionsEvent>()

fun ServiceEventFixture.backorderProductOptions(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    options: Map<Token<PRODUCT_OPTION>, DateTime>,
): BackorderProductOptionsEvent {
    return createEvent(BACKORDER_PRODUCT_OPTIONS, "${brandToken.id}-${productToken.id}") {
        BackorderProductOptionsEvent(brandToken, productToken, options)
    }
}

fun ServiceEventFixture.discontinueProductOptions(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    options: Set<Token<PRODUCT_OPTION>>,
): DiscontinueProductOptionsEvent {
    return createEvent(DISCONTINUE_PRODUCT_OPTIONS, "${brandToken.id}-${productToken.id}") {
        DiscontinueProductOptionsEvent(brandToken, productToken, options)
    }
}

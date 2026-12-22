@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.fulfillment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy

private val PRODUCT_OPTION_FULFILLMENT_STRATEGIES by eventIdentifier<
    Token<PRODUCT_OPTION>,
    ProductOptionFulfillmentStrategyEvent,
    >()

fun ServiceEventFixture.getProductOptionFulfillmentStrategyOrNull(
    productOptionToken: Token<PRODUCT_OPTION>,
): ProductOptionFulfillmentStrategyEvent? = getEventOrNull(PRODUCT_OPTION_FULFILLMENT_STRATEGIES, productOptionToken)

fun ServiceEventFixture.createProductOptionFulfillmentStrategy(
    productOptionToken: Token<PRODUCT_OPTION>,
    fulfillmentStrategy: ProductOptionFulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
): ProductOptionFulfillmentStrategyEvent = createEvent(
    id = PRODUCT_OPTION_FULFILLMENT_STRATEGIES,
    storeKey = productOptionToken,
) {
    ProductOptionFulfillmentStrategyEvent(
        productOptionToken = productOptionToken,
        fulfillmentStrategy = fulfillmentStrategy,
        version = 1L,
    )
}

fun ServiceEventFixture.updateProductOptionFulfillmentStrategy(
    productOptionToken: Token<PRODUCT_OPTION>,
    eventModifier: (event: ProductOptionFulfillmentStrategyEvent) -> ProductOptionFulfillmentStrategyEvent,
): ProductOptionFulfillmentStrategyEvent = updateEvent(
    id = PRODUCT_OPTION_FULFILLMENT_STRATEGIES,
    storedKey = productOptionToken,
    eventModifier = eventModifier,
)

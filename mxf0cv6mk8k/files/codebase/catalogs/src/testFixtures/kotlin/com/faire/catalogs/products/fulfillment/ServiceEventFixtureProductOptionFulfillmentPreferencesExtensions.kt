@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.fulfillment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior

private val PRODUCT_OPTION_FULFILLMENT_PREFERENCES by eventIdentifier<
    Token<PRODUCT_OPTION>,
    ProductOptionFulfillmentPreferencesEvent,
    >()

fun ServiceEventFixture.getProductOptionFulfillmentPreferencesOrNull(
    productOptionToken: Token<PRODUCT_OPTION>,
): ProductOptionFulfillmentPreferencesEvent? =
    getEventOrNull(PRODUCT_OPTION_FULFILLMENT_PREFERENCES, productOptionToken)

fun ServiceEventFixture.createProductOptionFulfillmentPreferences(
    productOptionToken: Token<PRODUCT_OPTION>,
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    fulfillmentBarcodes: List<String> = listOf(),
    fulfilledByFaireOutOfStockBehavior: FulfilledByFaireOutOfStockBehavior? = null,
): ProductOptionFulfillmentPreferencesEvent = createEvent(
    id = PRODUCT_OPTION_FULFILLMENT_PREFERENCES,
    storeKey = productOptionToken,
) {
    ProductOptionFulfillmentPreferencesEvent(
        productOptionToken = productOptionToken,
        productToken = productToken,
        brandToken = brandToken,
        version = 1L,
        fulfillmentBarcodes = fulfillmentBarcodes,
        fulfilledByFaireOutOfStockBehavior = fulfilledByFaireOutOfStockBehavior,
    )
}

fun ServiceEventFixture.updateProductOptionFulfillmentPreferences(
    productOptionToken: Token<PRODUCT_OPTION>,
    eventModifier: (event: ProductOptionFulfillmentPreferencesEvent) -> ProductOptionFulfillmentPreferencesEvent,
): ProductOptionFulfillmentPreferencesEvent = updateEvent(
    id = PRODUCT_OPTION_FULFILLMENT_PREFERENCES,
    storedKey = productOptionToken,
    eventModifier = eventModifier,
)

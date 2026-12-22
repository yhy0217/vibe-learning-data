@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val PRODUCT_ORDERABILITY_COUNTS by eventIdentifier<Token<PRODUCT>, ProductOrderabilityCountsEvent>()

fun ServiceEventFixture.createProductOrderabilityCounts(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    preorderableOptionsCount: Long,
    immediatelyOrderableOptionsCount: Long,
): ProductOrderabilityCountsEvent = createEvent(PRODUCT_ORDERABILITY_COUNTS, productToken) {
    ProductOrderabilityCountsEvent(
        version = 1L,
        brandToken = brandToken,
        productToken = productToken,
        preorderableOptionsCount = preorderableOptionsCount,
        immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
    )
}

fun ServiceEventFixture.updateProductOrderabilityCounts(
    productToken: Token<PRODUCT>,
    eventModifier: (event: ProductOrderabilityCountsEvent) -> ProductOrderabilityCountsEvent,
): ProductOrderabilityCountsEvent = updateEvent(
    id = PRODUCT_ORDERABILITY_COUNTS,
    storedKey = productToken,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.batchCreateProductOrderabilityCounts(
    mapper0: (ProductOrderabilityCountsEvent) -> ProductOrderabilityCountsEvent,
    vararg mappers: (ProductOrderabilityCountsEvent) -> ProductOrderabilityCountsEvent,
): List<ProductOrderabilityCountsEvent> {
    val defaultEvent = ProductOrderabilityCountsEvent(
        version = 1L,
        brandToken = "b_dummy".toToken(),
        productToken = "p_dummy".toToken(),
        preorderableOptionsCount = 0L,
        immediatelyOrderableOptionsCount = 0L,
    )

    return createEvents(
        id = PRODUCT_ORDERABILITY_COUNTS,
        defaultEvent = defaultEvent,
        keyExtractor = { productToken },
        eventProviders = listOf(mapper0) + mappers,
    )
}

@file:TagProductArea(ProductArea.TAXES)

package com.faire.catalogs.products

import com.faire.catalogs.products.tax.ProductOptionAvalaraTaxCodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val PRODUCT_OPTION_AVALARA_TAX_CODES by eventIdentifier<Token<PRODUCT_OPTION>, ProductOptionAvalaraTaxCodeEvent>()

fun ServiceEventFixture.createProductOptionAvalaraTaxCode(
    productOptionToken: Token<PRODUCT_OPTION>,
    avalaraTaxCode: String,
    version: Long = 1L,
    source: String = "",
    batchId: String? = null,
): ProductOptionAvalaraTaxCodeEvent = createEvent(
    id = PRODUCT_OPTION_AVALARA_TAX_CODES,
    storeKey = productOptionToken,
) {
    ProductOptionAvalaraTaxCodeEvent(
        productOptionToken = productOptionToken,
        avalaraTaxCode = avalaraTaxCode,
        version = version,
        source = source,
        batchId = batchId,
    )
}

fun ServiceEventFixture.updateProductOptionAvalaraTaxCode(
    productOptionToken: Token<PRODUCT_OPTION>,
    eventModifier: (event: ProductOptionAvalaraTaxCodeEvent) -> ProductOptionAvalaraTaxCodeEvent,
): ProductOptionAvalaraTaxCodeEvent = updateEvent(
    id = PRODUCT_OPTION_AVALARA_TAX_CODES,
    storedKey = productOptionToken,
    eventModifier = eventModifier,
)

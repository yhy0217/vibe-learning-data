@file:TagProductArea(ProductArea.TAXES)

package com.faire.catalogs.products

import com.faire.catalogs.products.tax.ProductOptionTaxProfileEvent
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.tax.ProductTaxProfileEvent

private val PRODUCT_TAX_PROFILES by eventIdentifier<String, ProductTaxProfileEvent>()
private val PRODUCT_OPTION_TAX_PROFILES by eventIdentifier<Token<PRODUCT_OPTION>, ProductOptionTaxProfileEvent>()

fun ServiceEventFixture.createProductTaxProfile(
    reducedRatesHash: String,
    reducedRates: List<ReducedTaxRate>,
): ProductTaxProfileEvent = createEvent(PRODUCT_TAX_PROFILES, reducedRatesHash) {
    ProductTaxProfileEvent(
        reducedRatesSha256Hash = reducedRatesHash,
        reducedRates = reducedRates.map { it.name },
    )
}

fun ServiceEventFixture.updateProductTaxProfile(
    reducedRatesHash: String,
    eventModifier: (event: ProductTaxProfileEvent) -> ProductTaxProfileEvent,
): ProductTaxProfileEvent = updateEvent(
    id = PRODUCT_TAX_PROFILES,
    storedKey = reducedRatesHash,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.createProductOptionTaxProfile(
    optionToken: Token<PRODUCT_OPTION>,
    brandToken: Token<BRAND>,
    reducedRatesHash: String?,
): ProductOptionTaxProfileEvent = createEvent(
    id = PRODUCT_OPTION_TAX_PROFILES,
    storeKey = optionToken,
) {
    ProductOptionTaxProfileEvent(
        brandToken = brandToken,
        productOptionToken = optionToken,
        reducedRatesSha256Hash = reducedRatesHash,
        version = 1L,
    )
}

fun ServiceEventFixture.updateProductOptionTaxProfile(
    optionToken: Token<PRODUCT_OPTION>,
    eventModifier: (event: ProductOptionTaxProfileEvent) -> ProductOptionTaxProfileEvent,
): ProductOptionTaxProfileEvent = updateEvent(
    id = PRODUCT_OPTION_TAX_PROFILES,
    storedKey = optionToken,
    eventModifier = eventModifier,
)

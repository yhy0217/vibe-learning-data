@file:TagProductArea(ProductArea.TAXES)

package com.faire.catalogs.products

import com.faire.catalogs.products.tax.TaxonomyTypeAvalaraTaxCodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val TAXONOMY_TYPE_AVALARA_TAX_CODES by eventIdentifier<Token<TAXONOMY_TYPE>, TaxonomyTypeAvalaraTaxCodeEvent>()

fun ServiceEventFixture.createTaxonomyTypeAvalaraTaxCode(
    taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    avalaraTaxCode: String,
    isRisky: Boolean = false,
    version: Long = 1L,
): TaxonomyTypeAvalaraTaxCodeEvent = createEvent(
    id = TAXONOMY_TYPE_AVALARA_TAX_CODES,
    storeKey = taxonomyTypeToken,
) {
    TaxonomyTypeAvalaraTaxCodeEvent(
        taxonomyTypeToken = taxonomyTypeToken,
        avalaraTaxCode = avalaraTaxCode,
        isRisky = isRisky,
        version = version,
    )
}

fun ServiceEventFixture.updateTaxonomyTypeAvalaraTaxCode(
    taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    eventModifier: (event: TaxonomyTypeAvalaraTaxCodeEvent) -> TaxonomyTypeAvalaraTaxCodeEvent,
): TaxonomyTypeAvalaraTaxCodeEvent = updateEvent(
    id = TAXONOMY_TYPE_AVALARA_TAX_CODES,
    storedKey = taxonomyTypeToken,
    eventModifier = eventModifier,
)

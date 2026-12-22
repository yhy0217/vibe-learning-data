@file:TagProductArea(ProductArea.PRODUCTS)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product

private val PRODUCT_OPTION_CREATION_SOURCES by
    eventIdentifier<Token<PRODUCT_OPTION>, ProductOptionCreationSourceEvent>()

fun ServiceEventFixture.createProductOptionCreationSource(
    productOptionToken: Token<PRODUCT_OPTION>,
    createdBy: Product.CreatedBy?,
    createdByUserToken: Token<USER>?,
    createdWith: Product.CreatedWith,
    createdWithApiPartnerToken: Token<API_PARTNER>?,
    brandToken: Token<BRAND>,
): ProductOptionCreationSourceEvent {
    return createEvent(PRODUCT_OPTION_CREATION_SOURCES, productOptionToken) {
        ProductOptionCreationSourceEvent(
            productOptionToken = productOptionToken,
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
            brandToken = brandToken,
        )
    }
}

@file:TagProductArea(ProductArea.PRODUCTS)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import org.joda.time.DateTime

private val PRODUCT_CREATION by eventIdentifier<Token<PRODUCT>, ProductCreationEvent>()
private val PRODUCT_CREATION_SOURCES by eventIdentifier<Token<PRODUCT>, ProductCreationSourceEvent>()

fun ServiceEventFixture.createProductCreation(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    createdAt: DateTime?,
    source: ProductCreationSource,
): ProductCreationEvent {
    return createEvent(PRODUCT_CREATION, productToken) {
        ProductCreationEvent(
            token = productToken,
            brandToken = brandToken,
            time = createdAt,
            source = source,
        )
    }
}

fun ServiceEventFixture.createProductCreationSource(
    productToken: Token<PRODUCT>,
    createdBy: Product.CreatedBy?,
    createdByUserToken: Token<USER>?,
    createdWith: Product.CreatedWith,
    createdWithApiPartnerToken: Token<API_PARTNER>?,
    brandToken: Token<BRAND>,
): ProductCreationSourceEvent {
    return createEvent(PRODUCT_CREATION_SOURCES, productToken) {
        ProductCreationSourceEvent(
            productToken = productToken,
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
            brandToken = brandToken,
        )
    }
}

fun ServiceEventFixture.getProductCreationSource(productToken: Token<PRODUCT>): ProductCreationSourceEvent {
    return getEvent(PRODUCT_CREATION_SOURCES, productToken)
}

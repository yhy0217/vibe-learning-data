package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.SessionData
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer

/**
 * Shapes the `/product-promo-messages` response: message assembly, the exclusivity merge, the
 * guaranteed-free-shipping suffix, the ships-from line, and the header tag badge row.
 *
 * An interface in the api module rather than a class in `backend-products` because
 * `BackendLayoutServiceCallerAdapter` calls it from `backend-layout` as the monolith side of the endpoint-2
 * shadow read, and Kotlin `internal` does not cross a module boundary.
 *
 * [generate] takes the retailer and brand already resolved by the caller rather than resolving them itself. The
 * `product-promo-messages` feature spec requires the response path and the header-tag-badge path to be given the
 * same brand and retailer; re-deriving them here would let the badge row describe a different brand snapshot
 * than the promo messages the badges are parsed from.
 *
 * [generate] sets the good margin flag for [optionToken], the PDP's selected option, when it qualifies.
 */
interface ProductPromoMessagesResponseGenerator {
    fun generate(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>?,
        sessionData: SessionData,
        retailer: Retailer?,
        brandToken: Token<BRAND>,
        brand: Brand,
    ): ProductPromoMessagesResponse
}

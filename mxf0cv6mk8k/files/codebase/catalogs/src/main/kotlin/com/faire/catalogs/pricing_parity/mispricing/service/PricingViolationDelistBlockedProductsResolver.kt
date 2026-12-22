package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.ViolationState

/**
 * Batch, brand-scoped form of the [CatalogsPricingViolationProductDelistCriteriaChecker] rule: a product stays
 * delisted while it has a DELISTED violation, or an IN_REVIEW violation while it is NOT_FOR_SALE. Keep the two in
 * step when the rule changes.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object PricingViolationDelistBlockedProductsResolver {
    fun findDelistBlockedProductTokensForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        val delisted = ProductOptionPriceViolationQueries.findProductTokensWithBrandViolationInState(
            session = session,
            brandToken = brandToken,
            productTokens = productTokens,
            violationState = ViolationState.DELISTED,
        )
        val inReviewWhileNotForSale = ProductOptionPriceViolationQueries.findProductTokensWithBrandViolationInState(
            session = session,
            brandToken = brandToken,
            productTokens = productTokens - delisted,
            violationState = ViolationState.IN_REVIEW,
            productState = Product.State.NOT_FOR_SALE,
        )
        return delisted + inReviewWhileNotForSale
    }
}

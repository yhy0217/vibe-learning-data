@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.api.ProductDelistCriteriaChecker
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.ViolationState
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsPricingViolationProductDelistCriteriaChecker @Inject constructor() :
    ProductDelistCriteriaChecker {
    override fun shouldBeDelisted(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        val hasDelistViolations = ProductOptionPriceViolationQueries.checkProductForViolationsInState(
            session = session,
            productToken = productToken,
            violationState = ViolationState.DELISTED,
        )

        val hasInReviewViolations by lazy(LazyThreadSafetyMode.NONE) {
            ProductOptionPriceViolationQueries.checkProductForViolationsInState(
                session = session,
                productToken = productToken,
                violationState = ViolationState.IN_REVIEW,
            )
        }

        val productState = ProductQueries.findByToken(session, productToken).states.state
        return hasDelistViolations || (productState == Product.State.NOT_FOR_SALE && hasInReviewViolations)
    }
}

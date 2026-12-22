package com.faire.catalogs.pricing_parity.brand_penalty.restore.service

import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.ViolationState
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reports products with a DELISTED violation, or an IN_REVIEW violation while still NOT_FOR_SALE, from the
 * brand's non-silent DIRECT audits. Appealed violations and soft-deleted products never count.
 *
 * This is narrower than CatalogsPricingViolationProductDelistCriteriaChecker, which delists on any audit, so
 * a brand whose only violations are cross-platform or silent can be restored while those products stay off sale.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class WspOutstandingViolationChecker @Inject constructor(
    private val transactor: Transactor,
) : OutstandingViolationChecker {
    override fun findOutstanding(brandToken: Token<BRAND>): List<OutstandingViolation> {
        val delistedProductTokens = transactor.callPrimaryReadOnly { session ->
            val auditTokens = CatalogPricingViolationAuditQueries.findNonSilentDirectTokensByBrandToken(
                session = session,
                brandToken = brandToken,
            )
            val delisted = ProductOptionPriceViolationQueries.findValidProductTokensByAuditTokens(
                session = session,
                auditTokens = auditTokens,
                violationState = ViolationState.DELISTED,
            )
            val inReviewWhileNotForSale = ProductOptionPriceViolationQueries.findValidProductTokensByAuditTokens(
                session = session,
                auditTokens = auditTokens,
                violationState = ViolationState.IN_REVIEW,
                productState = Product.State.NOT_FOR_SALE,
            )
            delisted + inReviewWhileNotForSale
        }
        return delistedProductTokens
            .sortedBy { it.id }
            .map { OutstandingViolation(type = OutstandingViolationType.WSP_PRODUCT_DELISTING, productToken = it) }
    }
}

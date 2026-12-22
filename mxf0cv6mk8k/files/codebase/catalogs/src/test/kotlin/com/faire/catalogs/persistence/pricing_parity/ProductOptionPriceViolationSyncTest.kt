package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_REVIEW_PRODUCT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.product.PriceRegion
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class ProductOptionPriceViolationSyncTest {
    @Test
    fun `sync copies additive replica fields from the event`() {
        val entity = DbCatalogProductOptionPriceViolation()
        val event = priceViolationEvent(
            pricingViolationAuditToken = Token.generate<PRICING_VIOLATION_AUDIT>(),
            pricingReviewProductToken = Token.generate<PRICING_REVIEW_PRODUCT>(),
            priceLastUpdated = DateTime(300L),
            createdAt = DateTime(100L),
            updatedAt = DateTime(200L),
        )

        entity.sync(event)

        with(entity) {
            assertThat(token).isEqualTo(event.token)
            assertThat(pricingViolationAuditToken).isEqualTo(event.pricingViolationAuditToken)
            assertThat(pricingReviewProductToken).isEqualTo(event.pricingReviewProductToken)
            assertThat(priceLastUpdated).isEqualTo(event.priceLastUpdated)
            assertThat(createdAt).isEqualTo(event.createdAt)
            assertThat(updatedAt).isEqualTo(event.updatedAt)
            assertThat(wasBackfilled).isTrue()
        }
    }

    @Test
    fun `sync leaves additive fields null when the event omits them`() {
        val entity = DbCatalogProductOptionPriceViolation()
        val event = priceViolationEvent()

        entity.sync(event)

        with(entity) {
            assertThat(pricingViolationAuditToken).isNull()
            assertThat(pricingReviewProductToken).isNull()
            assertThat(priceLastUpdated).isNull()
            assertThat(wasBackfilled).isFalse()
        }
    }

    private fun priceViolationEvent(
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>? = null,
        pricingReviewProductToken: Token<PRICING_REVIEW_PRODUCT>? = null,
        priceLastUpdated: DateTime? = null,
        createdAt: DateTime? = null,
        updatedAt: DateTime? = null,
    ): ProductOptionPriceViolationEvent = ProductOptionPriceViolationEvent(
        token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
        productToken = Token.generate<PRODUCT>(),
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        priceRegion = PriceRegion.USA,
        resolvedAt = null,
        firstDelistedAt = null,
        resolutionType = null,
        violationState = ViolationState.NEEDS_REVIEW,
        targetPrice = FaireMoney(amountCents = 20L, currency = "USD"),
        sourceProductLink = null,
        pricingViolationAuditToken = pricingViolationAuditToken,
        pricingReviewProductToken = pricingReviewProductToken,
        priceLastUpdated = priceLastUpdated,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

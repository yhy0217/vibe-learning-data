package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingReviewProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_REVIEW_PRODUCT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.PricingReviewProductEvent
import com.faire.proto.pricing_parity.PricingReviewProduct.NoMatchReason
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingReviewProductEventConsumerTest {
    @Test
    fun `sync creates a replica with every event field`() {
        val entity = DbCatalogPricingReviewProduct()
        val event = reviewProductEvent()

        entity.sync(event)

        with(entity) {
            assertThat(token).isEqualTo(event.token)
            assertThat(pricingViolationAuditToken).isEqualTo(event.pricingViolationAuditToken)
            assertThat(productToken).isEqualTo(event.productToken)
            assertThat(productOptionToken).isEqualTo(event.productOptionToken)
            assertThat(sourceProductLink).isEqualTo(event.sourceProductLink)
            assertThat(foundPriceMinor).isEqualTo(event.foundPriceMinor)
            assertThat(foundPriceCurrency).isEqualTo(event.foundPriceCurrency)
            assertThat(foundQuantity).isEqualTo(event.foundQuantity)
            assertThat(initialReviewerToken).isEqualTo(event.initialReviewerToken)
            assertThat(initialReviewStartedAt).isEqualTo(event.initialReviewStartedAt)
            assertThat(initialReviewEndedAt).isEqualTo(event.initialReviewEndedAt)
            assertThat(initialReviewComment).isEqualTo(event.initialReviewComment)
            assertThat(selectedForQa).isEqualTo(event.selectedForQa)
            assertThat(qaReviewerToken).isEqualTo(event.qaReviewerToken)
            assertThat(qaReviewStartedAt).isEqualTo(event.qaReviewStartedAt)
            assertThat(qaReviewEndedAt).isEqualTo(event.qaReviewEndedAt)
            assertThat(qaReviewComment).isEqualTo(event.qaReviewComment)
            assertThat(qaChangedMatch).isEqualTo(event.qaChangedMatch)
            assertThat(qaChangedPrice).isEqualTo(event.qaChangedPrice)
            assertThat(qaChangedQuantity).isEqualTo(event.qaChangedQuantity)
            assertThat(qaChangedSourceUrl).isEqualTo(event.qaChangedSourceUrl)
            assertThat(isCurrentlyEscalated).isEqualTo(event.isCurrentlyEscalated)
            assertThat(escalatedAt).isEqualTo(event.escalatedAt)
            assertThat(deEscalatedAt).isEqualTo(event.deEscalatedAt)
            assertThat(escalatedReviewerToken).isEqualTo(event.escalatedReviewerToken)
            assertThat(opsReviewComment).isEqualTo(event.opsReviewComment)
            assertThat(noMatchReason).isEqualTo(event.noMatchReason)
            assertThat(batchGroup).isEqualTo(event.batchGroup)
            assertThat(foundViolation).isEqualTo(event.foundViolation)
            assertThat(createdAt).isEqualTo(event.createdAt)
            assertThat(updatedAt).isEqualTo(event.updatedAt)
            assertThat(sourceVersion).isEqualTo(event.version)
        }
    }

    @Test
    fun `sync updates review fields from a later version`() {
        val entity = DbCatalogPricingReviewProduct()
        val created = reviewProductEvent()
        entity.sync(created)

        val updatedEvent = created.copy(
            version = 2L,
            foundViolation = true,
            batchGroup = 3L,
            selectedForQa = true,
            isCurrentlyEscalated = true,
            foundPriceMinor = 1500L,
            noMatchReason = NoMatchReason.SKU,
        )

        entity.sync(updatedEvent)

        with(entity) {
            assertThat(token).isEqualTo(created.token)
            assertThat(foundViolation).isTrue()
            assertThat(batchGroup).isEqualTo(3L)
            assertThat(selectedForQa).isTrue()
            assertThat(isCurrentlyEscalated).isTrue()
            assertThat(foundPriceMinor).isEqualTo(1500L)
            assertThat(noMatchReason).isEqualTo(NoMatchReason.SKU)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `sync records sourceVersion from the event for out-of-order comparison`() {
        val entity = DbCatalogPricingReviewProduct()
        entity.sync(reviewProductEvent(version = 6L))

        assertThat(entity.sourceVersion).isEqualTo(6L)
    }

    private fun reviewProductEvent(
        version: Long = 1L,
    ): PricingReviewProductEvent = PricingReviewProductEvent(
        token = Token.generate<PRICING_REVIEW_PRODUCT>(),
        version = version,
        pricingViolationAuditToken = Token.generate<PRICING_VIOLATION_AUDIT>(),
        productToken = Token.generate<PRODUCT>(),
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        sourceProductLink = "https://www.otherplatform.com/product".toHttpUrl(),
        foundPriceMinor = 900L,
        foundPriceCurrency = CurrencyUnit.USD,
        foundQuantity = 12L,
        initialReviewerToken = Token.generate<USER>(),
        initialReviewStartedAt = DateTime(300L),
        initialReviewEndedAt = DateTime(400L),
        initialReviewComment = "initial",
        selectedForQa = false,
        qaReviewerToken = null,
        qaReviewStartedAt = null,
        qaReviewEndedAt = null,
        qaReviewComment = null,
        qaChangedMatch = false,
        qaChangedPrice = false,
        qaChangedQuantity = false,
        qaChangedSourceUrl = false,
        isCurrentlyEscalated = false,
        escalatedAt = null,
        deEscalatedAt = null,
        escalatedReviewerToken = null,
        opsReviewComment = null,
        noMatchReason = null,
        batchGroup = 1L,
        foundViolation = false,
        createdAt = DateTime(100L),
        updatedAt = DateTime(200L),
    )
}

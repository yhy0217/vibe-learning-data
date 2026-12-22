package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATALOG_VERIFICATION_CHECK
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingViolationAuditEventConsumerTest {
    @Test
    fun `sync creates a replica with every event field`() {
        val entity = DbCatalogPricingViolationAudit()
        val event = auditEvent()

        entity.sync(event)

        with(entity) {
            assertThat(token).isEqualTo(event.token)
            assertThat(brandToken).isEqualTo(event.brandToken)
            assertThat(documentToken).isEqualTo(event.documentToken)
            assertThat(catalogVerificationCheckToken).isEqualTo(event.catalogVerificationCheckToken)
            assertThat(deadlineAt).isEqualTo(event.deadlineAt)
            assertThat(dsPartition).isEqualTo(event.dsPartition)
            assertThat(impressionsRank).isEqualTo(event.impressionsRank)
            assertThat(reviewState).isEqualTo(event.reviewState)
            assertThat(brandOutreachSentAt).isEqualTo(event.brandOutreachSentAt)
            assertThat(comment).isEqualTo(event.comment)
            assertThat(thirdPartySource).isEqualTo(event.thirdPartySource)
            assertThat(verificationType).isEqualTo(event.verificationType)
            assertThat(hasEscalatedProducts).isEqualTo(event.hasEscalatedProducts)
            assertThat(isPausedInReviewQueue).isEqualTo(event.isPausedInReviewQueue)
            assertThat(reviewSecondBatch).isEqualTo(event.reviewSecondBatch)
            assertThat(pricingVerifiedAt).isEqualTo(event.pricingVerifiedAt)
            assertThat(numPricingReviewProductsIndicatingViolation)
                .isEqualTo(event.numPricingReviewProductsIndicatingViolation)
            assertThat(isSilent).isEqualTo(event.isSilent)
            assertThat(createdAt).isEqualTo(event.createdAt)
            assertThat(updatedAt).isEqualTo(event.updatedAt)
            assertThat(sourceVersion).isEqualTo(event.version)
        }
    }

    @Test
    fun `sync updates mutable fields from a later version`() {
        val entity = DbCatalogPricingViolationAudit()
        val created = auditEvent()
        entity.sync(created)

        val updatedDeadline = DateTime(2_000L)
        val updatedEvent = created.copy(
            version = 2L,
            reviewState = PricingReviewState.REVIEWS_COMPLETED,
            brandOutreachSentAt = DateTime(1_500L),
            deadlineAt = updatedDeadline,
            hasEscalatedProducts = true,
            isPausedInReviewQueue = true,
            comment = "updated",
            isSilent = true,
        )

        entity.sync(updatedEvent)

        with(entity) {
            assertThat(token).isEqualTo(created.token)
            assertThat(reviewState).isEqualTo(PricingReviewState.REVIEWS_COMPLETED)
            assertThat(brandOutreachSentAt).isEqualTo(DateTime(1_500L))
            assertThat(deadlineAt).isEqualTo(updatedDeadline)
            assertThat(hasEscalatedProducts).isTrue()
            assertThat(isPausedInReviewQueue).isTrue()
            assertThat(comment).isEqualTo("updated")
            assertThat(isSilent).isTrue()
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `sync records sourceVersion from the event for out-of-order comparison`() {
        val entity = DbCatalogPricingViolationAudit()
        entity.sync(auditEvent(version = 5L))

        assertThat(entity.sourceVersion).isEqualTo(5L)
    }

    private fun auditEvent(
        version: Long = 1L,
    ): PricingViolationAuditEvent = PricingViolationAuditEvent(
        token = Token.generate<PRICING_VIOLATION_AUDIT>(),
        version = version,
        brandToken = Token.generate<BRAND>(),
        documentToken = Token.generate<DOCUMENT>(),
        catalogVerificationCheckToken = Token.generate<CATALOG_VERIFICATION_CHECK>(),
        deadlineAt = DateTime(1_000L),
        dsPartition = DateTime(500L),
        impressionsRank = 3L,
        reviewState = PricingReviewState.BRAND_OUTREACH,
        brandOutreachSentAt = null,
        comment = "",
        thirdPartySource = "amazon",
        verificationType = VerificationType.CROSS_PLATFORM,
        hasEscalatedProducts = false,
        isPausedInReviewQueue = false,
        reviewSecondBatch = false,
        pricingVerifiedAt = null,
        numPricingReviewProductsIndicatingViolation = 2L,
        isSilent = false,
        createdAt = DateTime(100L),
        updatedAt = DateTime(200L),
    )
}

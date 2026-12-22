package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealResolutionReason
import com.faire.proto.pricing_parity.AppealType
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingViolationAuditAppealEventConsumerTest {
    @Test
    fun `sync creates a replica with every event field`() {
        val entity = DbCatalogPricingViolationAuditAppeal()
        val event = appealEvent()

        entity.sync(event)

        with(entity) {
            assertThat(token).isEqualTo(event.token)
            assertThat(adminToken).isEqualTo(event.adminToken)
            assertThat(pricingViolationAuditToken).isEqualTo(event.pricingViolationAuditToken)
            assertThat(appealType).isEqualTo(event.appealType)
            assertThat(appealOtherNote).isEqualTo(event.appealOtherNote)
            assertThat(appealDecision).isEqualTo(event.appealDecision)
            assertThat(adminNote).isEqualTo(event.adminNote)
            assertThat(respondedAt).isEqualTo(event.respondedAt)
            assertThat(appealResolutionReason).isEqualTo(event.appealResolutionReason)
            assertThat(createdAt).isEqualTo(event.createdAt)
            assertThat(updatedAt).isEqualTo(event.updatedAt)
            assertThat(sourceVersion).isEqualTo(event.version)
        }
    }

    @Test
    fun `sync updates appeal decision fields from a later version`() {
        val entity = DbCatalogPricingViolationAuditAppeal()
        val created = appealEvent()
        entity.sync(created)

        val expectedRespondedAt = DateTime(3_000L)
        val updatedEvent = created.copy(
            version = 2L,
            appealDecision = AppealDecision.APPROVED,
            adminNote = "approved",
            respondedAt = expectedRespondedAt,
            appealResolutionReason = AppealResolutionReason.PRODUCT_MISMATCH,
            adminToken = Token.generate<USER>(),
        )

        entity.sync(updatedEvent)

        with(entity) {
            assertThat(token).isEqualTo(created.token)
            assertThat(appealDecision).isEqualTo(AppealDecision.APPROVED)
            assertThat(adminNote).isEqualTo("approved")
            assertThat(respondedAt).isEqualTo(expectedRespondedAt)
            assertThat(appealResolutionReason).isEqualTo(AppealResolutionReason.PRODUCT_MISMATCH)
            assertThat(adminToken).isEqualTo(updatedEvent.adminToken)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `sync records sourceVersion from the event for out-of-order comparison`() {
        val entity = DbCatalogPricingViolationAuditAppeal()
        entity.sync(appealEvent(version = 4L))

        assertThat(entity.sourceVersion).isEqualTo(4L)
    }

    private fun appealEvent(
        version: Long = 1L,
    ): PricingViolationAuditAppealEvent = PricingViolationAuditAppealEvent(
        token = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>(),
        version = version,
        adminToken = null,
        pricingViolationAuditToken = Token.generate<PRICING_VIOLATION_AUDIT>(),
        appealType = AppealType.INCORRECT_AUDIT,
        appealOtherNote = "note",
        appealDecision = null,
        adminNote = null,
        respondedAt = null,
        appealResolutionReason = null,
        createdAt = DateTime(100L),
        updatedAt = DateTime(200L),
    )
}

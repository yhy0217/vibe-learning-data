package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.api.isBadRequest
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewAuditStateValidator
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewAuditStateValidatorTest {
    private val session = mockk<ReadSession>()
    private val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()

    @Test
    fun `audit in initial review passes validation`() {
        assertThatCode {
            MsrpReviewAuditStateValidator.validateAuditIsActive(
                session,
                dbAuditWithState(MsrpReviewAuditState.IN_INITIAL_REVIEW),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `audit in secondary review passes validation`() {
        assertThatCode {
            MsrpReviewAuditStateValidator.validateAuditIsActive(
                session,
                dbAuditWithState(MsrpReviewAuditState.IN_SECONDARY_REVIEW),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `audit with completed reviews passes validation`() {
        assertThatCode {
            MsrpReviewAuditStateValidator.validateAuditIsActive(
                session,
                dbAuditWithState(MsrpReviewAuditState.REVIEWS_COMPLETED),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `audit handed off to the brand is rejected`() {
        assertThatThrownBy {
            MsrpReviewAuditStateValidator.validateAuditIsActive(
                session,
                dbAuditWithState(MsrpReviewAuditState.READY_FOR_BRAND),
            )
        }.isBadRequest("MSRP review audit $auditToken is not in an active state and cannot be edited")
    }

    private fun dbAuditWithState(state: MsrpReviewAuditState) = mockk<DbMsrpReviewAudit> {
        every { this@mockk.state } returns state
        every { token } returns auditToken
    }
}

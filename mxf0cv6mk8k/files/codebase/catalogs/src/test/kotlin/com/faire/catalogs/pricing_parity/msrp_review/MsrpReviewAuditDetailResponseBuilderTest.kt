package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewAuditDetailResponseBuilder
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewResponseCommonContext
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.GetMsrpReviewAuditDetailResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewAuditDetailResponseBuilderTest {
    private val session = mockk<ReadSession>()
    private val writeSession = mockk<WriteSession>()
    private val wireAdapter = mockk<WireAdapter>()

    @Test
    fun `populates source on view-audit when the shared context has a unique capture source`() {
        val response = buildResponse(
            context = context(source = MispricingIssueSource.SHOPIFY_INTEGRATION),
        )

        assertThat(response.source).isEqualTo(MispricingIssueSource.SHOPIFY_INTEGRATION)
    }

    @Test
    fun `leaves source unset on view-audit when there is no shared context`() {
        val response = buildResponse(context = null)

        assertThat(response.source).isNull()
    }

    @Test
    fun `leaves source unset on view-audit when the shared context has no unique source`() {
        val response = buildResponse(context = context(source = null))

        assertThat(response.source).isNull()
    }

    private fun buildResponse(
        context: MsrpReviewResponseCommonContext?,
    ): GetMsrpReviewAuditDetailResponse = MsrpReviewAuditDetailResponseBuilder.buildResponse(
        session = session,
        wireAdapter = wireAdapter,
        dbAudit = dbAudit(writeSession),
        dbItemPage = QueryResultWithTotalCount.empty(),
        pageNumber = 1,
        pageSize = 25,
        brandName = "Acme Apparel",
        context = context,
        reviewerFullNameByToken = mapOf(),
        numberOfItemsRequiringReviewByBpo = 0L,
        numberOfItemsRequiringReviewByQa = 0L,
        hasEscalatedItems = false,
    )

    private fun context(
        source: MispricingIssueSource?,
    ): MsrpReviewResponseCommonContext {
        return MsrpReviewResponseCommonContext(
            auditToken = Token.generate(),
            brandToken = Token.generate(),
            brandName = "Acme Apparel",
            dbOptionsByItemToken = mapOf(),
            productSummaryByToken = mapOf(),
            faireMsrpPriceByOptionToken = mapOf(),
            productUniversePricesByToken = mapOf(),
            source = source,
        )
    }

    /**
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers that return a DbEntity.
     */
    private fun dbAudit(writeSession: WriteSession): DbMsrpReviewAudit {
        writeSession.hashCode()
        val now = DateTime(0L)
        return mockk {
            every { token } returns Token.generate<MSRP_REVIEW_AUDIT>()
            every { brandToken } returns Token.generate<BRAND>()
            every { state } returns MsrpReviewAuditState.IN_SECONDARY_REVIEW
            every { isPaused } returns false
            every { reviewsCompletedAt } returns null
            every { readyForBrandAt } returns null
            every { createdAt } returns now
            every { updatedAt } returns now
        }
    }
}

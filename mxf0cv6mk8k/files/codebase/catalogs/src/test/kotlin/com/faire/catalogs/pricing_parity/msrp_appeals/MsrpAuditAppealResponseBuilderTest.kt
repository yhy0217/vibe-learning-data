package com.faire.catalogs.pricing_parity.msrp_appeals

import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.pricing_parity.msrp_appeals.service.MsrpAuditAppealResponseBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.proto.pricing_parity.msrp_review.AppealDecision
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditAppealsResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAppealResponseBuilderTest {

    private val session = mockk<ReadSession>()
    private val brandToken = Token.generate<BRAND>()
    private val brandName = "Test Brand"

    @Test
    fun `maps APPROVED decision to proto AppealDecision APPROVED`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken, decision = CatalogMsrpAppealDecision.APPROVED)
        val response = buildResponse(session, singlePage(session, dbAppeal))
        assertThat(response.msrpReviewAuditAppeals.single().decision).isEqualTo(AppealDecision.APPROVED)
    }

    @Test
    fun `maps REJECTED decision to proto AppealDecision REJECTED`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken, decision = CatalogMsrpAppealDecision.REJECTED)
        val response = buildResponse(session, singlePage(session, dbAppeal))
        assertThat(response.msrpReviewAuditAppeals.single().decision).isEqualTo(AppealDecision.REJECTED)
    }

    @Test
    fun `leaves decision null for pending appeals`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken, decision = null)
        val response = buildResponse(session, singlePage(session, dbAppeal))
        assertThat(response.msrpReviewAuditAppeals.single().decision).isNull()
    }

    @Test
    fun `maps CatalogMispricingResolutionReasons to MispricingFeedbackReasons`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(
            session,
            singlePage(session, dbAppeal),
            reasonsByFeedbackToken = mapOf(
                feedbackToken to listOf(
                    CatalogMispricingResolutionReason.WILL_CHANGE_ON_WEBSITE,
                    CatalogMispricingResolutionReason.OTHER,
                ),
            ),
        )
        assertThat(response.msrpReviewAuditAppeals.single().reasons)
            .containsExactly(
                MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                MispricingFeedbackReason.MISPRICING_FEEDBACK_REASON_OTHER,
            )
    }

    @Test
    fun `defaults reasons to empty list when reasons list is empty`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(
            session,
            singlePage(session, dbAppeal),
            reasonsByFeedbackToken = mapOf(feedbackToken to listOf()),
        )
        assertThat(response.msrpReviewAuditAppeals.single().reasons).isEmpty()
    }

    @Test
    fun `defaults reasons to empty list when feedback token absent`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(session, singlePage(session, dbAppeal))
        assertThat(response.msrpReviewAuditAppeals.single().reasons).isEmpty()
    }

    @Test
    fun `populates option counts from maps`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(
            session,
            singlePage(session, dbAppeal),
            optionCountByFeedbackToken = mapOf(feedbackToken to 7L),
            resolvedCountByFeedbackToken = mapOf(feedbackToken to 3L),
        )
        val responseAppeal = response.msrpReviewAuditAppeals.single()
        assertThat(responseAppeal.numProductOptions).isEqualTo(7L)
        assertThat(responseAppeal.numResolvedProductOptions).isEqualTo(3L)
    }

    @Test
    fun `defaults option counts to 0 when absent from maps`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(session, singlePage(session, dbAppeal))
        val responseAppeal = response.msrpReviewAuditAppeals.single()
        assertThat(responseAppeal.numProductOptions).isEqualTo(0L)
        assertThat(responseAppeal.numResolvedProductOptions).isEqualTo(0L)
    }

    @Test
    fun `empty page omitting brand token and name produces empty appeals list with correct pagination`() {
        val dbEmptyPage = QueryResultWithTotalCount<DbCatalogMsrpViolationAppeal>(totalCount = 42L, results = listOf())
        val response = MsrpAuditAppealResponseBuilder.buildResponse(
            session = session,
            dbAppealPage = dbEmptyPage,
            pageNumber = 2,
            pageSize = 25,
        )
        assertThat(response.msrpReviewAuditAppeals).isEmpty()
        assertThat(response.paginationData?.totalResults).isEqualTo(42L)
        assertThat(response.paginationData?.pageNumber).isEqualTo(2L)
    }

    @Test
    fun `populates source when all linked prices share a single source`() {
        val sources = listOf(
            MispricingIssueSource.BRAND_WEBSITE,
            MispricingIssueSource.SHOPIFY_INTEGRATION,
            MispricingIssueSource.AMAZON,
        )
        for (source in sources) {
            val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
            val dbAppeal = fakeAppeal(session, feedbackToken)
            val response = buildResponse(
                session,
                singlePage(session, dbAppeal),
                sourceByFeedbackToken = mapOf(feedbackToken to source),
            )
            assertThat(response.msrpReviewAuditAppeals.single().source).isEqualTo(source)
        }
    }

    @Test
    fun `leaves source unset when linked prices have mixed sources`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(
            session,
            singlePage(session, dbAppeal),
            sourceByFeedbackToken = mapOf(feedbackToken to null),
        )
        assertThat(response.msrpReviewAuditAppeals.single().source).isNull()
    }

    @Test
    fun `leaves source unset when no linked prices are provided`() {
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val dbAppeal = fakeAppeal(session, feedbackToken)
        val response = buildResponse(session, singlePage(session, dbAppeal))
        assertThat(response.msrpReviewAuditAppeals.single().source).isNull()
    }

    // ─── helpers ─────────────────────────────────────────────────────────────────

    private fun fakeAppeal(
        session: ReadSession,
        feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        decision: CatalogMsrpAppealDecision? = null,
        decidedByUserToken: Token<USER>? = null,
    ): DbCatalogMsrpViolationAppeal {
        session.hashCode()
        return mockk {
            every { token } returns Token.generate<MSRP_REVIEW_AUDIT_APPEAL>()
            every { mispricingResolutionFeedbackToken } returns feedbackToken
            every { this@mockk.decision } returns decision
            every { createdAt } returns FAIRE_EPOCH
            every { decidedAt } returns null
            every { this@mockk.decidedByUserToken } returns decidedByUserToken
        }
    }

    private fun singlePage(
        session: ReadSession,
        dbAppeal: DbCatalogMsrpViolationAppeal,
    ): QueryResultWithTotalCount<DbCatalogMsrpViolationAppeal> {
        session.hashCode()
        return QueryResultWithTotalCount(totalCount = 1L, results = listOf(dbAppeal))
    }

    private fun buildResponse(
        session: ReadSession,
        dbAppealPage: QueryResultWithTotalCount<DbCatalogMsrpViolationAppeal>,
        reasonsByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, List<CatalogMispricingResolutionReason>> = mapOf(),
        optionCountByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Long> = mapOf(),
        resolvedCountByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Long> = mapOf(),
        sourceByFeedbackToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, MispricingIssueSource?>? = null,
        pageNumber: Int = 1,
        pageSize: Int = 25,
    ): MsrpAuditAppealsResponse = MsrpAuditAppealResponseBuilder.buildResponse(
        session = session,
        dbAppealPage = dbAppealPage,
        brandToken = brandToken,
        brandName = brandName,
        reasonsByFeedbackToken = reasonsByFeedbackToken,
        optionCountByFeedbackToken = optionCountByFeedbackToken,
        resolvedCountByFeedbackToken = resolvedCountByFeedbackToken,
        sourceByFeedbackToken = sourceByFeedbackToken,
        pageNumber = pageNumber,
        pageSize = pageSize,
    )
}

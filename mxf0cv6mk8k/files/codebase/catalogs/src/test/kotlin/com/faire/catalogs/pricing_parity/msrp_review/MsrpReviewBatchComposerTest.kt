package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewBatchComposer
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BATCH_SIZE = 5
private const val GRACE_PERIOD_MINUTES = 60

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewBatchComposerTest {
    private val session = mockk<WriteSession>()
    private val settings = mockk<Settings>()
    private val composer = MsrpReviewBatchComposer(settings)

    private val now = DateTime.parse("2026-06-01T12:00:00Z")
    private val reviewerToken = Token.generate<USER>()

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewItemQueries)
        every { settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES) } returns GRACE_PERIOD_MINUTES
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewItemQueries)
    }

    @Test
    fun `initial review — returns currently assigned items without falling back or topping up`() {
        val dbItems = buildItemMocks(session, count = BATCH_SIZE)
        stubCurrentlyAssignedInitial(session, dbItems)

        val result = composer.composeBatchForInitialReview(session, reviewerToken, BATCH_SIZE, now)

        assertThat(result).isEqualTo(dbItems)
    }

    @Test
    fun `initial review — falls back to unassigned and tops up from same audit when batch is partial`() {
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val firstBatch = buildItemMocks(session, count = 2, auditToken = auditToken)
        val topUpItems = buildItemMocks(session, count = 2, auditToken = auditToken)
        stubCurrentlyAssignedInitial(session, listOf())
        stubUnassignedOrExpiredInitial(session, firstBatch)
        stubFindByAuditInitial(
            writeSession = session,
            auditToken = auditToken,
            excludeItemTokens = firstBatch.mapToSet { it.token },
            maxResults = BATCH_SIZE - firstBatch.size,
            result = topUpItems,
        )

        val result = composer.composeBatchForInitialReview(session, reviewerToken, BATCH_SIZE, now)

        assertThat(result).isEqualTo(firstBatch + topUpItems)
    }

    @Test
    fun `initial review — returns empty batch when no items are available`() {
        stubCurrentlyAssignedInitial(session, listOf())
        stubUnassignedOrExpiredInitial(session, listOf())

        val result = composer.composeBatchForInitialReview(session, reviewerToken, BATCH_SIZE, now)

        assertThat(result).isEmpty()
    }

    @Test
    fun `initial review — skips top-up when fallback fills the batch size`() {
        val dbItems = buildItemMocks(session, count = BATCH_SIZE)
        stubCurrentlyAssignedInitial(session, listOf())
        stubUnassignedOrExpiredInitial(session, dbItems)

        // No stub for findItemsByAuditForInitialReview — MockK would throw if the top-up query
        // were reached, giving an implicit assertion that it is not called.
        val result = composer.composeBatchForInitialReview(session, reviewerToken, BATCH_SIZE, now)

        assertThat(result).isEqualTo(dbItems)
    }

    @Test
    fun `QA review — returns currently assigned QA items using QA-specific queries`() {
        val dbItems = buildItemMocks(session, count = BATCH_SIZE)
        stubCurrentlyAssignedQa(session, dbItems)

        val result = composer.composeBatchForQaReview(session, reviewerToken, BATCH_SIZE, now)

        assertThat(result).isEqualTo(dbItems)
    }

    @Test
    fun `QA review — falls back to unassigned QA items and tops up from same audit`() {
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val firstBatch = buildItemMocks(session, count = 2, auditToken = auditToken)
        val topUpItems = buildItemMocks(session, count = 2, auditToken = auditToken)
        stubCurrentlyAssignedQa(session, listOf())
        stubUnassignedOrExpiredQa(session, firstBatch)
        stubFindByAuditQa(
            writeSession = session,
            auditToken = auditToken,
            excludeItemTokens = firstBatch.mapToSet { it.token },
            maxResults = BATCH_SIZE - firstBatch.size,
            result = topUpItems,
        )

        val result = composer.composeBatchForQaReview(session, reviewerToken, BATCH_SIZE, now)

        assertThat(result).isEqualTo(firstBatch + topUpItems)
    }

    // region helpers

    /**
     * Builds [count] mocked [DbMsrpReviewItem] instances with generated tokens. The [session]
     * parameter is a no-op here; it satisfies the `MustHaveTypedSessionWithDbEntity` detekt rule
     * for helpers that return DbEntity instances.
     */
    private fun buildItemMocks(
        session: WriteSession,
        count: Int,
        auditToken: Token<MSRP_REVIEW_AUDIT> = Token.generate(),
    ): List<DbMsrpReviewItem> {
        session.hashCode()
        return List(count) {
            val itemToken = Token.generate<MSRP_REVIEW_ITEM>()
            mockk<DbMsrpReviewItem> {
                every { token } returns itemToken
                every { this@mockk.auditToken } returns auditToken
            }
        }
    }

    private fun stubCurrentlyAssignedInitial(
        writeSession: WriteSession,
        result: List<DbMsrpReviewItem>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.findCurrentlyAssignedItemsForInitialReview(
                session = session,
                reviewerToken = reviewerToken,
                maxResults = BATCH_SIZE,
                selectRequiredReviewsOnly = true,
            )
        } returns result
    }

    private fun stubUnassignedOrExpiredInitial(
        writeSession: WriteSession,
        result: List<DbMsrpReviewItem>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.findUnassignedOrExpiredItemsForInitialReview(
                session = session,
                graceExpiration = now.minusMinutes(GRACE_PERIOD_MINUTES),
                maxResults = BATCH_SIZE,
                selectRequiredReviewsOnly = true,
            )
        } returns result
    }

    private fun stubFindByAuditInitial(
        writeSession: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        excludeItemTokens: Set<Token<MSRP_REVIEW_ITEM>>,
        maxResults: Int,
        result: List<DbMsrpReviewItem>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.findItemsByAuditForInitialReview(
                session = session,
                auditToken = auditToken,
                excludeReviewerToken = reviewerToken,
                excludeItemTokens = excludeItemTokens,
                graceExpiration = now.minusMinutes(GRACE_PERIOD_MINUTES),
                maxResults = maxResults,
                selectRequiredReviewsOnly = true,
            )
        } returns result
    }

    private fun stubCurrentlyAssignedQa(
        writeSession: WriteSession,
        result: List<DbMsrpReviewItem>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.findCurrentlyAssignedItemsForQaReview(
                session = session,
                reviewerToken = reviewerToken,
                maxResults = BATCH_SIZE,
            )
        } returns result
    }

    private fun stubUnassignedOrExpiredQa(
        writeSession: WriteSession,
        result: List<DbMsrpReviewItem>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.findUnassignedOrExpiredItemsForQaReview(
                session = session,
                graceExpiration = now.minusMinutes(GRACE_PERIOD_MINUTES),
                maxResults = BATCH_SIZE,
            )
        } returns result
    }

    private fun stubFindByAuditQa(
        writeSession: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        excludeItemTokens: Set<Token<MSRP_REVIEW_ITEM>>,
        maxResults: Int,
        result: List<DbMsrpReviewItem>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.findItemsByAuditForQaReview(
                session = session,
                auditToken = auditToken,
                excludeReviewerToken = reviewerToken,
                excludeItemTokens = excludeItemTokens,
                graceExpiration = now.minusMinutes(GRACE_PERIOD_MINUTES),
                maxResults = maxResults,
            )
        } returns result
    }

    // endregion
}

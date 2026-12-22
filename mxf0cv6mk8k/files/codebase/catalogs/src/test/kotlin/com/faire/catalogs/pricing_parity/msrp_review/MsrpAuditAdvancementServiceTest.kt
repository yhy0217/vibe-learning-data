package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.api.isIllegalStateException
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementOutcomeResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementOutcomeResolver.AuditAdvancementOutcome
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementService
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditSetupService
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldRouter
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAdvancementServiceTest {
    private val clock = mockk<Clock>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val msrpAuditSetupService = mockk<MsrpAuditSetupService>()
    private val outcomeResolver = mockk<MsrpAuditAdvancementOutcomeResolver>()
    private val readSession = mockk<ReadSession>(relaxed = true)
    private val writeSession = mockk<WriteSession>(relaxed = true)

    private val service = MsrpAuditAdvancementService(
        clock = clock,
        transactor = transactor,
        msrpAuditSetupService = msrpAuditSetupService,
        outcomeResolver = outcomeResolver,
    )

    private val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()

    @BeforeEach
    fun setUp() {
        // Left unstubbed for every scenario below: any code path that reaches one of these query
        // objects without an explicit stub fails the test with a MockKException instead of
        // silently running the real Yawn query against a mock session.
        mockkObject(MsrpReviewAuditQueries, MsrpReviewItemQueries)

        every { transactor.callPrimaryReadOnly(any(), any<KReadOnlySessionCall<Any>>()) } answers {
            secondArg<KReadOnlySessionCall<Any>>().invoke(readSession)
        }
        every { transactor.callPrimary(any(), any<KSessionCall<Any>>()) } answers {
            secondArg<KSessionCall<Any>>().invoke(writeSession)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewAuditQueries, MsrpReviewItemQueries)
    }

    @Test
    fun `advance is a no-op when the audit does not exist`() {
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns null

        service.processAudit(auditToken)
    }

    @Test
    fun `advance is a no-op when the audit is paused at read time`() {
        val dbAudit = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = true)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAudit

        service.processAudit(auditToken)
    }

    @Test
    fun `advance is a no-op when the resolved outcome is NoAction`() {
        val dbAudit = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAudit
        every { outcomeResolver.resolveOutcome(readSession, dbAudit) } returns AuditAdvancementOutcome.NoAction

        service.processAudit(auditToken)
    }

    @Test
    fun `advance is a no-op when the audit was paused between the read and write transactions`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.RequireFullInitialReview
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = true)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite

        service.processAudit(auditToken)
    }

    @Test
    fun `advance throws when advancing to QA review but the audit is no longer in initial review`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.AdvanceToQa(bypassStatus = null)
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_SECONDARY_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite

        assertThatThrownBy { service.processAudit(auditToken) }
            .isIllegalStateException(
                "Cannot advance audit $auditToken to QA review from state ${MsrpReviewAuditState.IN_SECONDARY_REVIEW}",
            )
    }

    @Test
    fun `advance throws when requiring full initial review but the audit is no longer in initial review`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.RequireFullInitialReview
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_SECONDARY_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite

        assertThatThrownBy { service.processAudit(auditToken) }
            .isIllegalStateException(
                "Cannot return audit $auditToken for full initial review from state ${MsrpReviewAuditState.IN_SECONDARY_REVIEW}",
            )
    }

    @Test
    fun `advance throws when advancing to reviews completed but the audit is no longer in secondary review`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_SECONDARY_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.AdvanceToReviewsCompleted
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite

        assertThatThrownBy { service.processAudit(auditToken) }
            .isIllegalStateException(
                "Cannot advance audit $auditToken to reviews completed from state ${MsrpReviewAuditState.IN_INITIAL_REVIEW}",
            )
    }

    @Test
    fun `advance transitions to QA review and samples items when the audit is still in initial review`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.AdvanceToQa(bypassStatus = null)
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite
        every { msrpAuditSetupService.performQaReviewSelectionMarking(writeSession, auditToken) } returns 3

        service.processAudit(auditToken)

        assertThat(dbAuditAtWrite.state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
    }

    @Test
    fun `advance skips QA review and completes immediately when sampling selects no items and none are pending`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.AdvanceToQa(bypassStatus = null)
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite
        every { msrpAuditSetupService.performQaReviewSelectionMarking(writeSession, auditToken) } returns 0
        every { MsrpReviewItemQueries.countItemsPendingQaReview(writeSession, auditToken) } returns 0L

        service.processAudit(auditToken)

        assertThat(dbAuditAtWrite.state).isEqualTo(MsrpReviewAuditState.REVIEWS_COMPLETED)
    }

    /**
     * A Direct CC or Shopify audit (both share this service) whose only QA-eligible item is one this
     * feature flagged via a targeted hold ([MsrpReviewQaHoldRouter]), not the random sampler. The
     * sampler finds nothing new to sample, but the held item is still pending QA, so the audit must
     * not skip straight to reviews-completed and enforce.
     */
    @Test
    fun `advance keeps the audit in secondary review when a targeted-hold item is still pending QA`() {
        val dbAuditAtRead = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(readSession, auditToken) } returns dbAuditAtRead
        every {
            outcomeResolver.resolveOutcome(readSession, dbAuditAtRead)
        } returns AuditAdvancementOutcome.AdvanceToQa(bypassStatus = null)
        val dbAuditAtWrite = stubAudit(state = MsrpReviewAuditState.IN_INITIAL_REVIEW, isPaused = false)
        every { MsrpReviewAuditQueries.findByTokenOrNull(writeSession, auditToken) } returns dbAuditAtWrite
        every { msrpAuditSetupService.performQaReviewSelectionMarking(writeSession, auditToken) } returns 0
        every { MsrpReviewItemQueries.countItemsPendingQaReview(writeSession, auditToken) } returns 1L

        service.processAudit(auditToken)

        assertThat(dbAuditAtWrite.state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
    }

    /**
     * [readSession] is a no-op here; it's present to satisfy the `MustHaveTypedSessionWithDbEntity`
     * detekt rule for helpers that return a DbEntity. The returned mock's [DbMsrpReviewAudit.state]
     * tracks [DbMsrpReviewAudit.transitionState] calls so tests can assert the state actually
     * transitioned instead of verifying the mock interaction directly.
     */
    private fun stubAudit(
        readSession: ReadSession = this.readSession,
        state: MsrpReviewAuditState,
        isPaused: Boolean,
    ): DbMsrpReviewAudit {
        readSession.hashCode()
        var currentState = state
        val dbAudit = mockk<DbMsrpReviewAudit>()
        every { dbAudit.token } returns auditToken
        every { dbAudit.state } answers { currentState }
        every { dbAudit.isPaused } returns isPaused
        every { dbAudit.transitionState(any(), any()) } answers { currentState = secondArg() }
        every { dbAudit.reviewsCompletedAt = any() } answers {}
        return dbAudit
    }
}

package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewRestartJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.ReviewItemOpsComment
import com.faire.catalogs.pricing_parity.msrp_review.scenario.MsrpReviewRestartJobHandlerTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewRestartJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: MsrpReviewRestartJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioFactory: MsrpReviewRestartJobHandlerTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private val baseTime: DateTime = DateTime.parse("2026-06-01T12:00:00Z")
    private lateinit var scenario: MsrpReviewRestartJobHandlerTestScenario
    private lateinit var reviewerToken: Token<USER>

    @BeforeEach
    fun setUp() {
        clock.setNow(baseTime)
        scenario = testScenarioRunner.setup(testScenarioFactory)
        reviewerToken = Token.generate()
    }

    @Test
    fun `resets completed review items and moves the audit back to initial review`() {
        val auditToken = scenario.completedReview.auditToken
        val itemToken = scenario.completedReview.fullyReviewedItemToken

        handler.handle(restartJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            assertThat(dbItem.initialReviewCompletedAt).isNull()
            assertThat(dbItem.initialReviewerToken).isNull()
            assertThat(dbItem.initialReviewAssignedAt).isNull()
            assertThat(dbItem.qaReviewCompletedAt).isNull()
            assertThat(dbItem.qaReviewerToken).isNull()
            assertThat(dbItem.observedPriceMinor).isNull()
            assertThat(dbItem.observedPriceCurrency).isNull()
            assertThat(dbItem.updatedByOpsUserToken).isEqualTo(reviewerToken)

            val dbAudit = MsrpReviewAuditQueries.findByToken(session, auditToken)
            assertThat(dbAudit.state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(dbAudit.reviewsCompletedAt).isNull()
        }
    }

    @Test
    fun `de-escalates currently escalated items and clears the audit escalation flags`() {
        val auditToken = scenario.secondaryReview.auditToken
        val escalatedItemToken = scenario.secondaryReview.escalatedReviewTokens.first()
        val normalItemToken = scenario.secondaryReview.notRequiringQaReviewTokens.first()

        val deEscalatedAt = clock.currentDateTime()
        handler.handle(restartJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            val dbEscalatedItem = MsrpReviewItemQueries.findByToken(session, escalatedItemToken)
            assertThat(dbEscalatedItem.isCurrentlyEscalated()).isFalse()
            assertThat(dbEscalatedItem.escalatedAt).isNull()
            assertThat(dbEscalatedItem.deEscalatedAt).isEqualTo(deEscalatedAt)
            assertThat(dbEscalatedItem.deEscalatedByUserToken).isEqualTo(reviewerToken)

            val dbNormalItem = MsrpReviewItemQueries.findByToken(session, normalItemToken)
            assertThat(dbNormalItem.escalatedAt).isNull()
            assertThat(dbNormalItem.deEscalatedAt).isNull()

            val dbAudit = MsrpReviewAuditQueries.findByToken(session, auditToken)
            assertThat(dbAudit.hasEscalatedItems).isFalse()
            assertThat(dbAudit.isEntireAuditEscalated).isFalse()
        }
    }

    @Test
    fun `does not re-de-escalate items that were already de-escalated`() {
        val auditToken = scenario.completedReview.auditToken
        val itemToken = scenario.completedReview.deEscalatedItemToken

        handler.handle(restartJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            assertThat(dbItem.deEscalatedAt).isEqualTo(scenario.completedReview.originalDeEscalatedAt)
            assertThat(dbItem.deEscalatedByUserToken).isEqualTo(scenario.completedReview.originalDeEscalatedByUserToken)
        }
    }

    @Test
    fun `applies per-item ops comments only to the targeted items`() {
        val auditToken = scenario.completedReview.auditToken
        val commentedItemToken = scenario.completedReview.fullyReviewedItemToken
        val otherItemToken = scenario.completedReview.deEscalatedItemToken

        handler.handle(
            restartJob(
                auditToken,
                ReviewItemOpsComment(itemToken = commentedItemToken, comment = "please re-check the price"),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewItemQueries.findByToken(session, commentedItemToken).opsComment)
                .isEqualTo("please re-check the price")
            assertThat(MsrpReviewItemQueries.findByToken(session, otherItemToken).opsComment).isNull()
        }
    }

    @Test
    fun `restarting an audit already in initial review keeps it there and still resets items`() {
        val auditToken = scenario.initialReview.auditToken
        val itemToken = scenario.initialReview.completedReviewTokens.first()

        handler.handle(restartJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state)
                .isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(MsrpReviewItemQueries.findByToken(session, itemToken).initialReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `unknown audit token is a no-op without exception`() {
        val unknownToken = Token.generate<MSRP_REVIEW_AUDIT>()

        handler.handle(restartJob(unknownToken))
    }

    private fun restartJob(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        vararg itemOpsComments: ReviewItemOpsComment,
    ): MsrpReviewRestartJob = MsrpReviewRestartJob(
        auditToken = auditToken,
        reviewerToken = reviewerToken,
        itemOpsComments = itemOpsComments.toList(),
    )
}

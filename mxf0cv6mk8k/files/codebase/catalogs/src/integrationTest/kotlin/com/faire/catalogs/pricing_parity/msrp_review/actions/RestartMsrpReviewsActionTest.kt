package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewRestartJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.ReviewItemOpsComment
import com.faire.catalogs.pricing_parity.msrp_review.restartMsrpReviews
import com.faire.catalogs.pricing_parity.msrp_review.scenario.RestartMsrpReviewsActionTestScenario
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RestartMsrpReviewsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: RestartMsrpReviewsActionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    private lateinit var scenario: RestartMsrpReviewsActionTestScenario
    private lateinit var adminUser: AdminUserTester
    private lateinit var reviewerToken: Token<USER>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        adminUser = scenario.opsReviewer
        reviewerToken = adminUser.basicUser.token!!.toToken()
    }

    @Test
    fun `restarting an active audit publishes job with audit token, reviewer token, and ops comments`() {
        val auditToken = scenario.completedReview.auditToken
        val itemToken = scenario.completedReview.fullyReviewedItemToken

        adminUser.restartMsrpReviews(
            auditToken,
            MsrpReviewItem(token = itemToken.id, opsComment = "please re-check"),
            MsrpReviewItem(token = Token.generate<MSRP_REVIEW_ITEM>().id),
        )

        assertThat(jobPublisher.publishedJobs<MsrpReviewRestartJob>())
            .containsExactly(
                MsrpReviewRestartJob(
                    auditToken = auditToken,
                    reviewerToken = reviewerToken,
                    itemOpsComments = listOf(ReviewItemOpsComment(itemToken = itemToken, comment = "please re-check")),
                ),
            )
    }

    @Test
    fun `restarting an active audit does not mutate the audit or items synchronously`() {
        val auditToken = scenario.completedReview.auditToken

        adminUser.restartMsrpReviews(auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state)
                .isEqualTo(MsrpReviewAuditState.REVIEWS_COMPLETED)
        }
    }

    @Test
    fun `non-active audit is rejected with 400 and publishes no job`() {
        val readyForBrandAuditToken = auditTestHelper.createAudit(
            brandToken = scenario.brand.token,
            state = MsrpReviewAuditState.READY_FOR_BRAND,
        )

        assertThatThrownBy {
            adminUser.restartMsrpReviews(readyForBrandAuditToken)
        }.isBadRequest("MSRP review audit $readyForBrandAuditToken is not in an active state and cannot be edited")

        assertThat(jobPublisher.publishedJobs<MsrpReviewRestartJob>()).isEmpty()
    }

    @Test
    fun `ops comment for item from a different audit is rejected with 400 and publishes no job`() {
        val auditToken = scenario.completedReview.auditToken
        val itemFromOtherAudit = scenario.initialReview.completedReviewTokens.first()

        assertThatThrownBy {
            adminUser.restartMsrpReviews(
                auditToken,
                MsrpReviewItem(token = itemFromOtherAudit.id, opsComment = "check this item"),
            )
        }.isBadRequest("One or more item tokens in the request do not belong to audit $auditToken")

        assertThat(jobPublisher.publishedJobs<MsrpReviewRestartJob>()).isEmpty()
    }

    @Test
    fun `ops comment on an in-audit item mixed with one from a different audit is rejected with 400 and publishes no job`() {
        val auditToken = scenario.completedReview.auditToken
        val itemInAudit = scenario.completedReview.fullyReviewedItemToken
        val itemFromOtherAudit = scenario.initialReview.completedReviewTokens.first()

        assertThatThrownBy {
            adminUser.restartMsrpReviews(
                auditToken,
                MsrpReviewItem(token = itemInAudit.id, opsComment = "in audit"),
                MsrpReviewItem(token = itemFromOtherAudit.id, opsComment = "different audit"),
            )
        }.isBadRequest("One or more item tokens in the request do not belong to audit $auditToken")

        assertThat(jobPublisher.publishedJobs<MsrpReviewRestartJob>()).isEmpty()
    }
}

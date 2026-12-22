package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.ApiException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForInitialReview
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.ClaimMsrpItemsForInitialReviewAction
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.UpdateMsrpReviewAuditPauseStateAction
import com.faire.catalogs.pricing_parity.msrp_review.scenario.ClaimMsrpItemsForInitialReviewActionTestScenario
import com.faire.catalogs.pricing_parity.msrp_review.submitInitialReview
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_BATCH_SIZE
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewRequest
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.UpdateMsrpReviewAuditPauseStateRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ClaimMsrpItemsForInitialReviewActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var testScenarioFactory: ClaimMsrpItemsForInitialReviewActionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var scenario: ClaimMsrpItemsForInitialReviewActionTestScenario
    private lateinit var claimer: AdminUserTester
    private lateinit var startOfDay: DateTime

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        claimer = adminUserTesterFactory.create(
            additionalRoles = setOf(UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING),
        )
        startOfDay = clock.currentDateTime().withTimeAtStartOfDay()
    }

    @Test
    fun `fresh reviewer claims a full batch and every item is soft-locked`() {
        val batchSize = settings.get(MSRP_REVIEW_BATCH_SIZE)
        val unreviewedAudit = scenario.initialReviewAllPending
        val expectedAssignedAt = clock.currentDateTime()

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(response.msrpReviewItems).hasSize(batchSize)
        assertThat(response.auditToken).isEqualTo(unreviewedAudit.auditToken.id)
        assertThat(response.brandToken).isEqualTo(unreviewedAudit.brand.token.id)
        assertThat(response.brandName).isEqualTo(unreviewedAudit.brand.name)
        assertThat(response.msrpReviewItems).allSatisfy { item ->
            assertThat(item.initialReviewerToken).isEqualTo(claimer.basicUser.token)
            assertThat(item.initialReviewAssignedAt).isEqualTo(expectedAssignedAt.millis)
            assertThat(item.productOptions.single().sourceUrl)
                .isEqualTo(ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL)
            assertThat(item.productOptions.single().sourceProductOptionName)
                .isEqualTo(ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME)
        }
    }

    @Test
    fun `re-claim by a reviewer holding items across two equally-aged audits returns a full single-audit batch`() {
        // Regression test for a bug that gave a reviewer fewer items than a full batch. A claim reads up
        // to a batch of items, then keeps only the ones from a single audit. When a reviewer holds items
        // in two audits created at the same time, the ordering mixes both audits' items together, so
        // keeping one audit throws the rest away. It cannot refill from the kept audit either, because
        // the reviewer already holds all of its items - so they are stuck with a short batch.
        //
        // Set up: pause the older audit so only these two can be claimed, and make the batch size equal
        // to one audit's item count so each claim takes a whole audit and leaves no leftover items that
        // could refill the batch and hide the bug.
        val sameCreatedAtAudits = scenario.initialReviewSameCreatedAtAudits
        val sameCreatedAtAuditTokenIds = sameCreatedAtAudits.mapToSet { it.auditToken.id }
        val perAuditItemCount = sameCreatedAtAudits.first().pendingReviewTokens.size
        settingsMutator.writeSingleValue(MSRP_REVIEW_BATCH_SIZE, perAuditItemCount)
        val pauseAction = scenario.opsReviewer.action<UpdateMsrpReviewAuditPauseStateAction>()
        pauseAction.updateMsrpReviewAuditPauseState(
            UpdateMsrpReviewAuditPauseStateRequest(
                auditToken = scenario.initialReviewAllPending.auditToken.id,
                shouldPause = true,
            ),
        )

        // Claim every item in one of the two audits.
        val firstClaim = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())
        val firstAuditTokenId = firstClaim.auditToken!!
        assertThat(firstAuditTokenId).isIn(sameCreatedAtAuditTokenIds)

        // Pause that audit so the reviewer's held items in it are hidden. The next claim then takes the
        // other audit, so now the reviewer holds all the items in both audits.
        pauseAction.updateMsrpReviewAuditPauseState(
            UpdateMsrpReviewAuditPauseStateRequest(auditToken = firstAuditTokenId, shouldPause = true),
        )
        val secondClaim = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())
        val secondAuditTokenId = secondClaim.auditToken!!
        assertThat(secondAuditTokenId).isIn(sameCreatedAtAuditTokenIds)
        assertThat(secondAuditTokenId).isNotEqualTo(firstAuditTokenId)

        // Unpause the first audit so both are visible again. The next claim now sees held items from both
        // audits at once - the exact case that used to return a short batch.
        pauseAction.updateMsrpReviewAuditPauseState(
            UpdateMsrpReviewAuditPauseStateRequest(auditToken = firstAuditTokenId, shouldPause = false),
        )

        val reclaim = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(reclaim.msrpReviewItems).hasSize(perAuditItemCount)
        assertThat(reclaim.msrpReviewItems.mapToSet { it.auditToken }).hasSize(1)
        assertThat(reclaim.auditToken).isIn(sameCreatedAtAuditTokenIds)
    }

    @Test
    fun `reviewer that already holds items in an audit gets them plus a same-audit top-up`() {
        val batchSize = settings.get(MSRP_REVIEW_BATCH_SIZE)
        val heldCount = 3

        // Shrink the batch so the first claim leaves the reviewer holding only a partial batch, then
        // restore it so the claim under test tops that hold back up to a full batch from the same audit.
        settingsMutator.writeSingleValue(MSRP_REVIEW_BATCH_SIZE, heldCount)
        val alreadyHeldTokens = claimer.claimItemsForInitialReview(startOfDay)
        settingsMutator.writeSingleValue(MSRP_REVIEW_BATCH_SIZE, batchSize)
        clock.setNow(clock.currentDateTime().plusMinutes(30))

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(alreadyHeldTokens).hasSize(heldCount)
        assertThat(response.msrpReviewItems).hasSize(batchSize)
        assertThat(response.msrpReviewItems.map { it.token!!.toToken<MSRP_REVIEW_ITEM>() })
            .containsAll(alreadyHeldTokens)
        response.msrpReviewItems.forEach { item ->
            assertThat(item.initialReviewerToken).isEqualTo(claimer.basicUser.token)
            assertThat(item.initialReviewAssignedAt).isEqualTo(clock.currentTimeMillis())
        }
        // resolving `initialReviewerName` from the replicated `fullName` column.
        response.msrpReviewItems
            .filter { it.token!!.toToken<MSRP_REVIEW_ITEM>() in alreadyHeldTokens }
            .forEach { item ->
                assertThat(item.initialReviewerName).isNotNull()
            }
    }

    @Test
    fun `stale assignment past grace window is reassigned to the new reviewer`() {
        val gracePeriodMinutes = settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES)
        val pendingTokens = scenario.initialReview.pendingReviewTokens
        clock.setNow(clock.currentDateTime().plusMinutes(gracePeriodMinutes + 30))
        val claimNow = clock.currentDateTime()

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(response.msrpReviewItems.map { it.token!!.toToken<MSRP_REVIEW_ITEM>() })
            .containsExactlyInAnyOrderElementsOf(pendingTokens)
        assertThat(response.auditToken).isEqualTo(scenario.initialReview.auditToken.id)
        assertThat(response.msrpReviewItems).allSatisfy { item ->
            assertThat(item.initialReviewerToken).isEqualTo(claimer.basicUser.token)
            assertThat(item.initialReviewAssignedAt).isEqualTo(claimNow.millis)
        }
    }

    @Test
    fun `still-warm assignment within grace window is not reassigned`() {
        val warmHeldTokens = scenario.initialReview.pendingReviewTokens

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        // The warm assignment on another reviewer's items is honoured: they are not handed to this
        // reviewer, who instead claims from the untouched unreviewed audit.
        assertThat(response.auditToken)
            .isEqualTo(scenario.initialReviewAllPending.auditToken.id)
        assertThat(response.msrpReviewItems.map { it.token!!.toToken<MSRP_REVIEW_ITEM>() })
            .doesNotContainAnyElementsOf(warmHeldTokens)
    }

    @Test
    fun `paused audits are skipped in favour of unpaused ones`() {
        // Past the grace window the older initialReview audit's now-stale items would be claimed first;
        // pausing that audit must divert the claim to the younger, unpaused initialReviewAllPending audit.
        val gracePeriodMinutes = settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES)
        clock.setNow(clock.currentDateTime().plusMinutes(gracePeriodMinutes + 30))
        scenario.opsReviewer.action<UpdateMsrpReviewAuditPauseStateAction>()
            .updateMsrpReviewAuditPauseState(
                UpdateMsrpReviewAuditPauseStateRequest(
                    auditToken = scenario.initialReview.auditToken.id,
                    shouldPause = true,
                ),
            )

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(response.auditToken).isEqualTo(scenario.initialReviewAllPending.auditToken.id)
        assertThat(response.msrpReviewItems.map { it.token!!.toToken<MSRP_REVIEW_ITEM>() })
            .doesNotContainAnyElementsOf(scenario.initialReview.pendingReviewTokens)
    }

    @Test
    fun `reviewsCompletedToday counts only this reviewer's reviews completed since startOfDay`() {
        val completedCount = 7
        val claimedTokens = claimer.claimItemsForInitialReview(startOfDay)
        claimer.submitInitialReview(
            *claimedTokens.take(completedCount).map { noMatchDecision(it) }.toTypedArray(),
        )

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(response.reviewsCompletedToday).isEqualTo(completedCount.toLong())
    }

    @Test
    fun `missing startOfDayMillis throws 400`() {
        assertThatThrownBy {
            claimer.action<ClaimMsrpItemsForInitialReviewAction>()
                .claimMsrpItemsForInitialReview(ClaimMsrpItemsForInitialReviewRequest())
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `no eligible items leaves the response empty and writes nothing`() {
        // Fully review every claimable item across all audits so nothing remains to claim: the audit
        // holder submits its warm-held pending items, then this reviewer drains the unreviewed audit
        // one batch at a time.
        scenario.initialReviewer.submitInitialReview(
            *scenario.initialReview.pendingReviewTokens.map { noMatchDecision(it) }.toTypedArray(),
        )
        do {
            val drainedTokens = claimer.claimItemsForInitialReview(startOfDay)
            if (drainedTokens.isNotEmpty()) {
                claimer.submitInitialReview(*drainedTokens.map { noMatchDecision(it) }.toTypedArray())
            }
        } while (drainedTokens.isNotEmpty())

        val response = claimer.action<ClaimMsrpItemsForInitialReviewAction>()
            .claimMsrpItemsForInitialReview(claimRequest())

        assertThat(response.msrpReviewItems).isEmpty()
        assertThat(response.auditToken).isNull()
        assertThat(response.brandToken).isNull()
        assertThat(response.brandName).isNull()
        assertThat(response.pageInAudit).isNull()
        assertThat(response.totalPagesInAudit).isNull()

        // The empty claim wrote nothing: this reviewer holds no freshly-assigned, unsubmitted items.
        transactor.callPrimaryReadOnly { session ->
            val dbClaimerHeldUnsubmitted = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { items ->
                    addEq(items.initialReviewerToken, claimer.basicUser.token!!.toToken<USER>())
                    addIsNull(items.initialReviewCompletedAt)
                }.list()
            }
            assertThat(dbClaimerHeldUnsubmitted).isEmpty()
        }
    }

    private fun claimRequest(startOfDay: DateTime = this.startOfDay): ClaimMsrpItemsForInitialReviewRequest {
        return ClaimMsrpItemsForInitialReviewRequest(startOfDayMillis = startOfDay.millis)
    }

    private fun noMatchDecision(itemToken: Token<MSRP_REVIEW_ITEM>): MsrpReviewItem {
        return MsrpReviewItem(
            token = itemToken.id,
            noMatchReason = MsrpReviewTestScenarioUtils.INITIAL_NO_MATCH_REASON.toNoMatchReason(),
        )
    }
}

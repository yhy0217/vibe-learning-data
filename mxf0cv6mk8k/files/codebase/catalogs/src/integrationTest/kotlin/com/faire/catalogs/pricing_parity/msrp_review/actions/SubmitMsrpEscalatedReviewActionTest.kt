package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewItemTestHelper
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.scenario.SubmitMsrpEscalatedReviewActionTestScenario
import com.faire.catalogs.pricing_parity.msrp_review.submitEscalatedReview
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_SELLER_NAME_260916
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpEscalatedReviewResponse
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SubmitMsrpEscalatedReviewActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: SubmitMsrpEscalatedReviewActionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var msrpReviewItemTestHelper: MsrpReviewItemTestHelper

    private lateinit var scenario: SubmitMsrpEscalatedReviewActionTestScenario
    private lateinit var adminUser: AdminUserTester
    private lateinit var reviewerToken: Token<USER>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        adminUser = scenario.opsReviewer
        reviewerToken = adminUser.basicUser.token!!.toToken()
    }

    @Test
    fun `empty request succeeds and writes nothing`() {
        val response = adminUser.submitEscalatedReview()

        assertThat(response).isEqualTo(SubmitMsrpEscalatedReviewResponse())
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `escalated item with no-match review is de-escalated and saves decision`() {
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                opsComment = "looks like a mismatch",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }

            assertThat(item.noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
            assertThat(item.opsComment).isEqualTo("looks like a mismatch")
            assertThat(item.escalatedAt).isNull()
            assertThat(item.deEscalatedAt).isEqualTo(submittedAt)
            assertThat(item.deEscalatedByUserToken).isEqualTo(reviewerToken)
            assertThat(item.updatedByOpsUserToken).isEqualTo(reviewerToken)
            assertThat(item.initialReviewCompletedAt).isNotNull()
            assertThat(item.observedPriceMinor).isNull()
            assertThat(item.observedPriceCurrency).isNull()
            assertThat(item.observedCaseSize).isNull()
            assertThat(item.noPriceReason).isNull()
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.secondaryReview.auditToken))
    }

    @Test
    fun `escalated item with price-and-case-size review clears escalation and saves decision`() {
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                observedPrice = FaireMoney(amountCents = 1_999L, currency = "USD"),
                observedCaseSize = 6L,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }

            assertThat(item.observedPriceMinor).isEqualTo(1_999L)
            assertThat(item.observedPriceCurrency).isEqualTo("USD".toCurrencyUnit())
            assertThat(item.observedCaseSize).isEqualTo(6L)
            assertThat(item.deEscalatedAt).isEqualTo(submittedAt)
            assertThat(item.deEscalatedByUserToken).isEqualTo(reviewerToken)
            assertThat(item.updatedByOpsUserToken).isEqualTo(reviewerToken)
            assertThat(item.initialReviewCompletedAt).isNotNull()
            assertThat(item.noMatchReason).isNull()
            assertThat(item.noPriceReason).isNull()
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.secondaryReview.auditToken))
    }

    @Test
    fun `escalated secondary-review item with comment only stays a pending QA review and clears escalation`() {
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                opsComment = "send it back for another QA pass",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }

            assertThat(item.opsComment).isEqualTo("send it back for another QA pass")
            assertThat(item.escalatedAt).isNull()
            assertThat(item.deEscalatedAt).isEqualTo(submittedAt)
            assertThat(item.deEscalatedByUserToken).isEqualTo(reviewerToken)
            assertThat(item.updatedByOpsUserToken).isEqualTo(reviewerToken)
            // The recorded QA review is cleared but qaReviewRequired stays set, so the item is pending
            // QA again and blocks audit completion until another QA reviewer verifies it.
            assertThat(item.qaReviewRequired).isTrue()
            assertThat(item.qaReviewCompletedAt).isNull()
            assertThat(item.qaReviewerToken).isNull()
            assertThat(item.qaReviewAssignedAt).isNull()
            // The decision fields from initial review are preserved for the next QA reviewer.
            assertThat(item.initialReviewCompletedAt).isNotNull()
            assertThat(item.noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.secondaryReview.auditToken))
    }

    @Test
    fun `escalated initial-review item with comment only resets item and clears escalation`() {
        val itemToken = scenario.initialReview.escalatedReviewTokens.first()

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                opsComment = "needs another round of initial review",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }

            assertThat(item.opsComment).isEqualTo("needs another round of initial review")
            assertThat(item.escalatedAt).isNull()
            assertThat(item.deEscalatedAt).isEqualTo(submittedAt)
            assertThat(item.deEscalatedByUserToken).isEqualTo(reviewerToken)
            assertThat(item.updatedByOpsUserToken).isEqualTo(reviewerToken)
            // The item is reset, so it returns to its state prior to initial review.
            assertThat(item.initialReviewCompletedAt).isNull()
            assertThat(item.initialReviewerToken).isNull()
            assertThat(item.noMatchReason).isNull()
            assertThat(item.brandMatchConfirmed).isNull()
            assertThat(item.brandMatchReason).isNull()
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.initialReview.auditToken))
    }

    @Test
    fun `escalated item with Brand Match only and a comment is rejected without resetting`() {
        val itemToken = scenario.initialReview.escalatedReviewTokens.first()
        transactor.callPrimary { session ->
            val item = MsrpReviewItemQueries.findByToken(session, itemToken)
            item.brandMatchConfirmed = true
            item.brandMatchReason = null
            session.update(item)
        }
        val storedInitialReviewCompletedAt = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findByToken(session, itemToken).initialReviewCompletedAt!!
        }

        assertThatThrownBy {
            adminUser.submitEscalatedReview(
                MsrpReviewItem(
                    token = itemToken.id,
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                    opsComment = "confirming brand match",
                ),
            )
        }.isBadRequest(
            "MSRP review item $itemToken must have exactly one of the following: " +
                "no match reason, no price reason, or both price and case size.",
        )

        transactor.callPrimaryReadOnly { session ->
            val item = MsrpReviewItemQueries.findByToken(session, itemToken)
            with(item) {
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
                assertThat(initialReviewCompletedAt).isEqualTo(storedInitialReviewCompletedAt)
                assertThat(escalatedAt).isNotNull()
                assertThat(deEscalatedAt).isNull()
            }
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `escalated item with Seller Name only and a comment is rejected without resetting`() {
        val itemToken = scenario.initialReview.escalatedReviewTokens.first()
        transactor.callPrimary { session ->
            val item = MsrpReviewItemQueries.findByToken(session, itemToken)
            item.sellerName = MsrpReviewItemTestHelper.SELLER_NAME
            session.update(item)
        }
        val storedInitialReviewCompletedAt = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findByToken(session, itemToken).initialReviewCompletedAt!!
        }

        assertThatThrownBy {
            adminUser.submitEscalatedReview(
                MsrpReviewItem(
                    token = itemToken.id,
                    sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                    opsComment = "updating seller name",
                ),
            )
        }.isBadRequest(
            "MSRP review item $itemToken must have exactly one of the following: " +
                "no match reason, no price reason, or both price and case size.",
        )

        transactor.callPrimaryReadOnly { session ->
            val item = MsrpReviewItemQueries.findByToken(session, itemToken)
            with(item) {
                assertThat(sellerName).isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)
                assertThat(initialReviewCompletedAt).isEqualTo(storedInitialReviewCompletedAt)
                assertThat(escalatedAt).isNotNull()
                assertThat(deEscalatedAt).isNull()
            }
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `escalated item with Brand Match and a complete decision is de-escalated and persists Brand Match`() {
        val itemToken = scenario.initialReview.escalatedReviewTokens.first()

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                opsComment = "resolved with brand match",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = MsrpReviewItemQueries.findByToken(session, itemToken)
            with(item) {
                assertThat(noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
                assertThat(deEscalatedAt).isNotNull()
                assertThat(escalatedAt).isNull()
                assertThat(initialReviewCompletedAt).isNotNull()
                assertThat(opsComment).isEqualTo("resolved with brand match")
            }
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.initialReview.auditToken))
    }

    @Test
    fun `non-escalated item with complete review overwrites decision without touching escalation fields`() {
        val itemToken = scenario.initialReview.completedReviewTokens.single()

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_PRICE_MISSING_FROM_SOURCE,
                opsComment = "correcting earlier decision",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }

            assertThat(item.noPriceReason).isEqualTo(MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE)
            assertThat(item.opsComment).isEqualTo("correcting earlier decision")
            assertThat(item.updatedByOpsUserToken).isEqualTo(reviewerToken)
            assertThat(item.escalatedAt).isNull()
            assertThat(item.deEscalatedAt).isNull()
            assertThat(item.deEscalatedByUserToken).isNull()
            assertThat(item.initialReviewCompletedAt).isNotNull()
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.initialReview.auditToken))
    }

    @Test
    fun `unknown item token is rejected with 400`() {
        val unknownToken = Token.generate<MSRP_REVIEW_ITEM>()

        assertThatThrownBy {
            adminUser.submitEscalatedReview(
                MsrpReviewItem(
                    token = unknownToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
            )
        }.isBadRequest("MSRP review item $unknownToken was not found")

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `amazon-sourced ops-edit without Brand Match is rejected`() {
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(itemToken, ProductUniverseProductOptionPriceSource.AMAZON)

        assertThatThrownBy {
            adminUser.submitEscalatedReview(
                MsrpReviewItem(
                    token = itemToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    opsComment = "resolving without Brand Match",
                ),
            )
        }.isBadRequest("MSRP review item $itemToken is Amazon-sourced and requires a Brand Match answer.")

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }
            assertThat(item.deEscalatedAt).isNull()
            assertThat(item.brandMatchConfirmed).isNull()
            assertThat(item.brandMatchReason).isNull()
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `amazon-sourced comment-only ops-edit is not gated on Brand Match`() {
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(itemToken, ProductUniverseProductOptionPriceSource.AMAZON)

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                opsComment = "send it back for another QA pass",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }
            assertThat(item.deEscalatedAt).isNotNull()
            assertThat(item.qaReviewCompletedAt).isNull()
            assertThat(item.brandMatchConfirmed).isNull()
            assertThat(item.brandMatchReason).isNull()
        }
    }

    @Test
    fun `amazon-sourced ops-edit without Brand Match succeeds when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914, value = false)
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(itemToken, ProductUniverseProductOptionPriceSource.AMAZON)

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                opsComment = "resolving without Brand Match",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }
            with(item) {
                assertThat(deEscalatedAt).isNotNull()
                assertThat(noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `amazon-sourced ops-edit without Seller Name is rejected`() {
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(itemToken, ProductUniverseProductOptionPriceSource.AMAZON)

        assertThatThrownBy {
            adminUser.submitEscalatedReview(
                MsrpReviewItem(
                    token = itemToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                    opsComment = "resolving without Seller Name",
                ),
            )
        }.isBadRequest("MSRP review item $itemToken is Amazon-sourced and requires a non-blank Seller Name.")

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }
            assertThat(item.deEscalatedAt).isNull()
            assertThat(item.sellerName).isNull()
        }

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `amazon-sourced ops-edit without Seller Name succeeds when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_SELLER_NAME_260916, value = false)
        val itemToken = scenario.secondaryReview.escalatedReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(itemToken, ProductUniverseProductOptionPriceSource.AMAZON)

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = itemToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                opsComment = "resolving without Seller Name",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == itemToken }
            with(item) {
                assertThat(deEscalatedAt).isNotNull()
                assertThat(noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
                assertThat(sellerName).isNull()
            }
        }
    }

    @Test
    fun `advancement job is published once when multiple items from the same audit are submitted`() {
        val (token1, token2) = scenario.initialReview.escalatedReviewTokens

        adminUser.submitEscalatedReview(
            MsrpReviewItem(
                token = token1.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
            MsrpReviewItem(
                token = token2.id,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_PRICE_MISSING_FROM_SOURCE,
            ),
        )

        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(scenario.initialReview.auditToken))
    }
}

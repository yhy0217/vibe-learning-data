package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewQaHoldReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewItemTestHelper
import com.faire.catalogs.pricing_parity.msrp_review.audit.MsrpReviewTestScenarioUtils
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForQaReview
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.GetMsrpReviewAuditDetailAction
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.scenario.SubmitMsrpQaReviewOfItemsActionTestScenario
import com.faire.catalogs.pricing_parity.msrp_review.submitQaReview
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_SELLER_NAME_260916
import com.faire.catalogs.test.brands.BrandBuilder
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
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpQaReviewOfItemsResponse
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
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
internal class SubmitMsrpQaReviewOfItemsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: SubmitMsrpQaReviewOfItemsActionTestScenario.Factory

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

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var scenario: SubmitMsrpQaReviewOfItemsActionTestScenario
    private lateinit var qaReviewer: AdminUserTester
    private lateinit var reviewerToken: Token<USER>
    private lateinit var startOfDay: DateTime

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        qaReviewer = scenario.qaReviewer
        reviewerToken = qaReviewer.basicUser.token!!.toToken()
        startOfDay = clock.currentDateTime().withTimeAtStartOfDay()
    }

    @Test
    fun `empty request succeeds and writes nothing`() {
        val claimedTokens = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .map { it.token!!.toToken<MSRP_REVIEW_ITEM>() }

        val response = qaReviewer.submitQaReview()

        assertThat(response).isEqualTo(SubmitMsrpQaReviewOfItemsResponse())
        transactor.callPrimaryReadOnly { session ->
            val itemsByToken = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.associateBy { it.token }
            for (claimedToken in claimedTokens) {
                assertThat(itemsByToken.getValue(claimedToken).qaReviewCompletedAt).isNull()
            }
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `happy path persists each decision plus comment, change flags, and stamps QA as completed`() {
        val claimedByToken = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .associateBy { it.token!!.toToken<MSRP_REVIEW_ITEM>() }

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()
        qaReviewer.submitQaReview(
            claimedByToken.getValue(scenario.secondaryReview.priceAndCaseSizeReviewTokens.single()).copy(
                qaReviewComment = "QA price updated",
                observedPrice = FaireMoney(amountCents = 2_000L, currency = "USD"),
                observedCaseSize = 12L,
            ),
            claimedByToken.getValue(scenario.secondaryReview.noMatchReviewTokens.single()).copy(
                qaReviewComment = "QA changed match reason",
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_COLOR,
            ),
            // Resubmitted unchanged, so its no-price decision and all change flags stay put.
            claimedByToken.getValue(scenario.secondaryReview.noPriceReviewTokens.single()).copy(
                qaReviewComment = "QA same no-price reason",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val itemsByToken = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.associateBy { it.token }

            for (claimedToken in claimedByToken.keys) {
                val item = itemsByToken.getValue(claimedToken)
                assertThat(item.qaReviewerToken).isEqualTo(reviewerToken)
                assertThat(item.qaReviewCompletedAt).isEqualTo(submittedAt)
            }

            val priceItem = itemsByToken.getValue(scenario.secondaryReview.priceAndCaseSizeReviewTokens.single())
            assertThat(priceItem.qaReviewComment).isEqualTo("QA price updated")
            assertThat(priceItem.observedPriceMinor).isEqualTo(2_000L)
            assertThat(priceItem.observedPriceCurrency).isEqualTo("USD".toCurrencyUnit())
            assertThat(priceItem.observedCaseSize).isEqualTo(12L)
            assertThat(priceItem.hasQaChangedPrice).isTrue()
            assertThat(priceItem.hasQaChangedCaseSize).isTrue()
            assertThat(priceItem.hasQaChangedMatch).isFalse()
            assertThat(priceItem.hasQaChangedPriceFound).isFalse()

            val noMatchItem = itemsByToken.getValue(scenario.secondaryReview.noMatchReviewTokens.single())
            assertThat(noMatchItem.qaReviewComment).isEqualTo("QA changed match reason")
            assertThat(noMatchItem.noMatchReason).isEqualTo(MsrpReviewNoMatchReason.COLOR)
            assertThat(noMatchItem.hasQaChangedMatch).isTrue()
            assertThat(noMatchItem.hasQaChangedPriceFound).isFalse()
            assertThat(noMatchItem.hasQaChangedPrice).isFalse()
            assertThat(noMatchItem.hasQaChangedCaseSize).isFalse()

            val noPriceItem = itemsByToken.getValue(scenario.secondaryReview.noPriceReviewTokens.single())
            assertThat(noPriceItem.qaReviewComment).isEqualTo("QA same no-price reason")
            assertThat(noPriceItem.noPriceReason).isEqualTo(MsrpReviewTestScenarioUtils.INITIAL_NO_PRICE_REASON)
            assertThat(noPriceItem.hasQaChangedPriceFound).isFalse()
            assertThat(noPriceItem.hasQaChangedMatch).isFalse()
            assertThat(noPriceItem.hasQaChangedPrice).isFalse()
            assertThat(noPriceItem.hasQaChangedCaseSize).isFalse()

            val dbAudit = MsrpReviewAuditQueries.findByToken(session, scenario.secondaryReview.auditToken)!!
            assertThat(dbAudit.hasEscalatedItems).isTrue()
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(auditToken = scenario.secondaryReview.auditToken))
    }

    @Test
    fun `unchanged decision yields all-false change flags`() {
        val claimedItems = qaReviewer.claimItemsForQaReview(startOfDay).msrpReviewItems
        val claimedTokens = claimedItems.map { it.token!!.toToken<MSRP_REVIEW_ITEM>() }

        // Resubmit every claimed item exactly as it came back, making no changes.
        qaReviewer.submitQaReview(*claimedItems.toTypedArray())

        transactor.callPrimaryReadOnly { session ->
            val itemsByToken = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.associateBy { it.token }
            for (claimedToken in claimedTokens) {
                val item = itemsByToken.getValue(claimedToken)
                assertThat(item.hasQaChangedMatch).isFalse()
                assertThat(item.hasQaChangedPriceFound).isFalse()
                assertThat(item.hasQaChangedPrice).isFalse()
                assertThat(item.hasQaChangedCaseSize).isFalse()
            }
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(auditToken = scenario.secondaryReview.auditToken))
    }

    @Test
    fun `escalated item stamps escalatedAt and keeps the recorded QA decision and change flags`() {
        val claimedByToken = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .associateBy { it.token!!.toToken<MSRP_REVIEW_ITEM>() }

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()
        qaReviewer.submitQaReview(
            claimedByToken.getValue(scenario.secondaryReview.priceAndCaseSizeReviewTokens.single()).copy(
                isEscalated = true,
                qaReviewComment = "QA flagging for senior review",
                observedPrice = FaireMoney(amountCents = 9_999L, currency = "USD"),
                observedCaseSize = 99L,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == scenario.secondaryReview.priceAndCaseSizeReviewTokens.single() }
            assertThat(item.escalatedAt).isEqualTo(submittedAt)
            assertThat(item.qaReviewCompletedAt).isEqualTo(submittedAt)
            assertThat(item.qaReviewerToken).isEqualTo(reviewerToken)
            assertThat(item.qaReviewComment).isEqualTo("QA flagging for senior review")
            assertThat(item.observedPriceMinor).isEqualTo(9_999L)
            assertThat(item.observedPriceCurrency).isEqualTo("USD".toCurrencyUnit())
            assertThat(item.observedCaseSize).isEqualTo(99L)
            assertThat(item.noMatchReason).isNull()
            assertThat(item.noPriceReason).isNull()
            assertThat(item.hasQaChangedMatch).isFalse()
            assertThat(item.hasQaChangedPriceFound).isFalse()
            assertThat(item.hasQaChangedPrice).isTrue()
            assertThat(item.hasQaChangedCaseSize).isTrue()

            val dbAudit = MsrpReviewAuditQueries.findByToken(session, scenario.secondaryReview.auditToken)!!
            assertThat(dbAudit.hasEscalatedItems).isTrue()
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(auditToken = scenario.secondaryReview.auditToken))
    }

    @Test
    fun `unknown item token is rejected with 400`() {
        val unknownToken = Token.generate<MSRP_REVIEW_ITEM>()
        assertThatThrownBy {
            qaReviewer.submitQaReview(
                MsrpReviewItem(
                    token = unknownToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
            )
        }.isBadRequest("MSRP review item $unknownToken was not found")
    }

    @Test
    fun `non-escalated item with no decision is rejected with 400`() {
        qaReviewer.claimItemsForQaReview(startOfDay)
        val noMatchToken = scenario.secondaryReview.noMatchReviewTokens.single()

        assertThatThrownBy {
            qaReviewer.submitQaReview(
                MsrpReviewItem(token = noMatchToken.id, qaReviewComment = "missing decision"),
            )
        }.isBadRequest(
            "MSRP review item ${noMatchToken.id} must have exactly one of the following: " +
                "no match reason, no price reason, or both price and case size.",
        )

        transactor.callPrimaryReadOnly { session ->
            val item = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == noMatchToken }
            assertThat(item.qaReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `a single bad item rejects the whole request without persisting the valid items`() {
        qaReviewer.claimItemsForQaReview(startOfDay)
        val noMatchToken = scenario.secondaryReview.noMatchReviewTokens.single()
        val noPriceToken = scenario.secondaryReview.noPriceReviewTokens.single()

        assertThatThrownBy {
            qaReviewer.submitQaReview(
                MsrpReviewItem(
                    token = noMatchToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
                // No decision set → rejects the whole request.
                MsrpReviewItem(token = noPriceToken.id),
            )
        }.isBadRequest(
            "MSRP review item ${noPriceToken.id} must have exactly one of the following: " +
                "no match reason, no price reason, or both price and case size.",
        )

        transactor.callPrimaryReadOnly { session ->
            val itemsByToken = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.associateBy { it.token }
            assertThat(itemsByToken.getValue(noMatchToken).qaReviewCompletedAt).isNull()
            assertThat(itemsByToken.getValue(noPriceToken).qaReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `amazon-sourced item persists Brand Match and option source on QA submit`() {
        val amazonToken = scenario.secondaryReview.priceAndCaseSizeReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == amazonToken.id }
        assertThat(claimedItem.productOptions.single().source).isEqualTo(MispricingIssueSource.AMAZON)

        qaReviewer.submitQaReview(
            claimedItem.copy(
                brandMatchOutcome = MsrpReviewItemTestHelper.BRAND_MATCH_NOT_CONFIRMED_OUTCOME,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == amazonToken }
            with(dbItem) {
                assertThat(brandMatchConfirmed).isFalse()
                assertThat(brandMatchReason)
                    .isEqualTo(MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY)
                assertThat(qaReviewCompletedAt).isNotNull()
            }
        }

        val detailItem = qaReviewer.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(
                token = scenario.secondaryReview.auditToken,
                page = null,
                pageSize = null,
            )
            .msrpReviewItems
            .single { it.token == amazonToken.id }
        with(detailItem) {
            assertThat(brandMatchOutcome).isEqualTo(MsrpReviewItemTestHelper.BRAND_MATCH_NOT_CONFIRMED_OUTCOME)
            assertThat(productOptions.single().source).isEqualTo(MispricingIssueSource.AMAZON)
        }
    }

    @Test
    fun `non-amazon QA item submits successfully with no Brand Match fields`() {
        val nonAmazonToken = scenario.secondaryReview.noPriceReviewTokens.single()
        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == nonAmazonToken.id }

        qaReviewer.submitQaReview(claimedItem)

        transactor.callPrimaryReadOnly { session ->
            val dbItem = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == nonAmazonToken }
            with(dbItem) {
                assertThat(qaReviewCompletedAt).isNotNull()
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `mixed-source QA audit gates Brand Match per item and submits the batch together`() {
        val amazonToken = scenario.secondaryReview.noMatchReviewTokens.single()
        val nonAmazonToken = scenario.secondaryReview.noPriceReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedByToken = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .associateBy { it.token!!.toToken<MSRP_REVIEW_ITEM>() }
        assertThat(claimedByToken.getValue(amazonToken).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.AMAZON)
        assertThat(claimedByToken.getValue(nonAmazonToken).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.BRAND_WEBSITE)

        assertThatThrownBy {
            qaReviewer.submitQaReview(
                claimedByToken.getValue(amazonToken),
                claimedByToken.getValue(nonAmazonToken),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a Brand Match answer.")

        qaReviewer.submitQaReview(
            claimedByToken.getValue(amazonToken).copy(
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
            claimedByToken.getValue(nonAmazonToken),
        )

        transactor.callPrimaryReadOnly { session ->
            val itemsByToken = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.associateBy { it.token }
            with(itemsByToken.getValue(amazonToken)) {
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
                assertThat(qaReviewCompletedAt).isNotNull()
            }
            with(itemsByToken.getValue(nonAmazonToken)) {
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
                assertThat(qaReviewCompletedAt).isNotNull()
            }
        }
    }

    @Test
    fun `explicit UNKNOWN Brand Match outcome is rejected on Amazon-sourced QA items`() {
        val amazonToken = scenario.secondaryReview.noMatchReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == amazonToken.id }

        assertThatThrownBy {
            qaReviewer.submitQaReview(
                claimedItem.copy(
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
                ),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a Brand Match answer.")
    }

    @Test
    fun `amazon-sourced QA item submits without Brand Match when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914, value = false)
        val amazonToken = scenario.secondaryReview.noMatchReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == amazonToken.id }

        qaReviewer.submitQaReview(claimedItem.copy(sellerName = MsrpReviewItemTestHelper.SELLER_NAME))

        transactor.callPrimaryReadOnly { session ->
            val dbItem = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }.single { it.token == amazonToken }
            with(dbItem) {
                assertThat(qaReviewCompletedAt).isNotNull()
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `sellerName from initial review round-trips into QA claim and is overwritten on QA submit`() {
        val noMatchToken = scenario.secondaryReview.noMatchReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(noMatchToken, ProductUniverseProductOptionPriceSource.AMAZON)
        transactor.callPrimary { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, noMatchToken)
            dbItem.sellerName = MsrpReviewItemTestHelper.SELLER_NAME
            session.update(dbItem)
        }

        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == noMatchToken.id }
        assertThat(claimedItem.sellerName).isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)

        qaReviewer.submitQaReview(
            claimedItem.copy(
                qaReviewComment = "QA updated seller name",
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.QA_SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, noMatchToken)
            with(dbItem) {
                assertThat(sellerName).isEqualTo(MsrpReviewItemTestHelper.QA_SELLER_NAME)
                assertThat(qaReviewCompletedAt).isNotNull()
            }
        }
    }

    @Test
    fun `blank sellerName on Amazon-sourced QA submit is rejected and does not overwrite`() {
        val noMatchToken = scenario.secondaryReview.noMatchReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(noMatchToken, ProductUniverseProductOptionPriceSource.AMAZON)
        transactor.callPrimary { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, noMatchToken)
            dbItem.sellerName = MsrpReviewItemTestHelper.SELLER_NAME
            session.update(dbItem)
        }

        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == noMatchToken.id }

        assertThatThrownBy {
            qaReviewer.submitQaReview(
                claimedItem.copy(
                    qaReviewComment = "QA clearing seller name",
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                    sellerName = null,
                ),
            )
        }.isBadRequest(
            "MSRP review item $noMatchToken is Amazon-sourced and requires a non-blank Seller Name.",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, noMatchToken)
            with(dbItem) {
                assertThat(sellerName).isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)
                assertThat(qaReviewCompletedAt).isNull()
            }
        }
    }

    @Test
    fun `Amazon-sourced QA item submits without a sellerName when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_SELLER_NAME_260916, value = false)
        val amazonToken = scenario.secondaryReview.noMatchReviewTokens.single()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedItem = qaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == amazonToken.id }

        qaReviewer.submitQaReview(
            claimedItem.copy(
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(qaReviewCompletedAt).isNotNull()
                assertThat(sellerName).isNull()
            }
        }
    }

    @Test
    fun `QA submit clears an existing targeted hold regardless of the new decision`() {
        val brand = brandBuilderProvider.get().build()
        val freshAuditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)
        val itemToken = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findItemTokensByAudit(session, freshAuditToken).single()
        }
        transactor.callPrimary { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            dbItem.qaHoldReason = MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED
            session.update(dbItem)
        }

        val freshQaReviewer = adminUserTesterFactory.create(additionalRoles = setOf(UserRole.QA_REVIEWER_OF_MSRP_PRICING))
        val claimedItem = freshQaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == itemToken.id }
        freshQaReviewer.submitQaReview(
            claimedItem.copy(
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                qaReviewComment = "resolved by QA",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            assertThat(dbItem.qaHoldReason).isNull()
            assertThat(dbItem.qaReviewCompletedAt).isNotNull()
        }
    }

    @Test
    fun `QA submit does not clear a targeted hold on an item escalated instead of resolved`() {
        val brand = brandBuilderProvider.get().build()
        val freshAuditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)
        val itemToken = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findItemTokensByAudit(session, freshAuditToken).single()
        }
        transactor.callPrimary { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            dbItem.qaHoldReason = MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED
            session.update(dbItem)
        }

        val freshQaReviewer = adminUserTesterFactory.create(additionalRoles = setOf(UserRole.QA_REVIEWER_OF_MSRP_PRICING))
        val claimedItem = freshQaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == itemToken.id }
        freshQaReviewer.submitQaReview(
            claimedItem.copy(
                isEscalated = true,
                qaReviewComment = "escalating for senior review",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            assertThat(dbItem.qaHoldReason).isEqualTo(MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED)
            assertThat(dbItem.escalatedAt).isNotNull()
        }
    }

    @Test
    fun `QA submit never creates a targeted hold even for a Brand-Match-No decision that reaches enforcement`() {
        val brand = brandBuilderProvider.get().build()
        val freshAuditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)
        val itemToken = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findItemTokensByAudit(session, freshAuditToken).single()
        }
        msrpReviewItemTestHelper.setItemPriceSource(itemToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val freshQaReviewer = adminUserTesterFactory.create(additionalRoles = setOf(UserRole.QA_REVIEWER_OF_MSRP_PRICING))
        val claimedItem = freshQaReviewer.claimItemsForQaReview(startOfDay)
            .msrpReviewItems
            .single { it.token == itemToken.id }
        freshQaReviewer.submitQaReview(
            claimedItem.copy(
                // Matches the seeded reference MSRP exactly, so the decision resolves to
                // MarkPending: it reaches enforcement, which would trigger a hold if this ran
                // through the initial-review router.
                observedPrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
                observedCaseSize = 1L,
                brandMatchOutcome = MsrpReviewItemTestHelper.BRAND_MATCH_NOT_CONFIRMED_OUTCOME,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                qaReviewComment = "still not confirmed",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            assertThat(dbItem.qaHoldReason).isNull()
            assertThat(dbItem.qaReviewCompletedAt).isNotNull()
        }
    }
}

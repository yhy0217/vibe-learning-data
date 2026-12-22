package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.ApiException
import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewItemTestHelper
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForInitialReviewResponse
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.GetMsrpReviewAuditDetailAction
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.scenario.SubmitMsrpInitialReviewOfItemsActionTestScenario
import com.faire.catalogs.pricing_parity.msrp_review.submitEscalatedReview
import com.faire.catalogs.pricing_parity.msrp_review.submitInitialReview
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_SELLER_NAME_260916
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpInitialReviewOfItemsResponse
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
internal class SubmitMsrpInitialReviewOfItemsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: SubmitMsrpInitialReviewOfItemsActionTestScenario.Factory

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

    private lateinit var scenario: SubmitMsrpInitialReviewOfItemsActionTestScenario
    private lateinit var reviewer: AdminUserTester
    private lateinit var reviewerToken: Token<USER>
    private lateinit var auditToken: Token<MSRP_REVIEW_AUDIT>
    private lateinit var pendingTokens: List<Token<MSRP_REVIEW_ITEM>>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        reviewer = scenario.initialReviewer
        reviewerToken = reviewer.basicUser.token!!.toToken()
        auditToken = scenario.initialReview.auditToken
        pendingTokens = scenario.initialReview.pendingReviewTokens
    }

    @Test
    fun `empty request succeeds and writes nothing`() {
        val response = reviewer.submitInitialReview()

        assertThat(response).isEqualTo(SubmitMsrpInitialReviewOfItemsResponse())
        transactor.callPrimaryReadOnly { session ->
            val dbPendingItems = MsrpReviewItemQueries.findByTokens(session, pendingTokens)
            assertThat(dbPendingItems).allSatisfy { dbItem ->
                assertThat(dbItem.initialReviewCompletedAt).isNull()
            }
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>()).isEmpty()
    }

    @Test
    fun `happy path persists each decision plus comment and stamps the review as completed`() {
        val (foundPriceToken, noMatchToken, noPriceToken) = pendingTokens

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()
        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = foundPriceToken.id,
                initialReviewComment = "looks good",
                observedPrice = FaireMoney(amountCents = 1234L, currency = "USD"),
                observedCaseSize = 6L,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
            MsrpReviewItem(
                token = noMatchToken.id,
                initialReviewComment = "no match",
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
            MsrpReviewItem(
                token = noPriceToken.id,
                initialReviewComment = "no price",
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_PRICE_MISSING_FROM_SOURCE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItemsByToken = MsrpReviewItemQueries
                .findByTokens(session, listOf(foundPriceToken, noMatchToken, noPriceToken))
                .associateBy { it.token }

            dbItemsByToken.values.forEach { dbItem ->
                assertThat(dbItem.initialReviewerToken).isEqualTo(reviewerToken)
                assertThat(dbItem.initialReviewCompletedAt).isEqualTo(submittedAt)
            }

            val dbFoundPrice = dbItemsByToken.getValue(foundPriceToken)
            assertThat(dbFoundPrice.initialReviewComment).isEqualTo("looks good")
            assertThat(dbFoundPrice.observedPriceMinor).isEqualTo(1234L)
            assertThat(dbFoundPrice.observedPriceCurrency).isEqualTo("USD".toCurrencyUnit())
            assertThat(dbFoundPrice.observedCaseSize).isEqualTo(6L)
            assertThat(dbFoundPrice.sellerName).isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)
            assertThat(dbFoundPrice.noMatchReason).isNull()
            assertThat(dbFoundPrice.noPriceReason).isNull()

            val dbNoMatch = dbItemsByToken.getValue(noMatchToken)
            assertThat(dbNoMatch.initialReviewComment).isEqualTo("no match")
            assertThat(dbNoMatch.noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
            assertThat(dbNoMatch.observedPriceMinor).isNull()
            assertThat(dbNoMatch.observedCaseSize).isNull()

            val dbNoPrice = dbItemsByToken.getValue(noPriceToken)
            assertThat(dbNoPrice.initialReviewComment).isEqualTo("no price")
            assertThat(dbNoPrice.noPriceReason).isEqualTo(MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE)
            assertThat(dbNoPrice.observedPriceMinor).isNull()
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(auditToken = auditToken))
    }

    @Test
    fun `escalated item is stamped escalated with decision and comment kept`() {
        val token = pendingTokens.first()

        clock.setNow(clock.currentDateTime().plusMinutes(5))
        val submittedAt = clock.currentDateTime()
        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = token.id,
                isEscalated = true,
                initialReviewComment = "needs senior eyes",
                observedPrice = FaireMoney(amountCents = 999L, currency = "USD"),
                observedCaseSize = 2L,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, token)
            assertThat(dbItem.escalatedAt).isEqualTo(submittedAt)
            assertThat(dbItem.initialReviewCompletedAt).isEqualTo(submittedAt)
            assertThat(dbItem.initialReviewerToken).isEqualTo(reviewerToken)
            assertThat(dbItem.initialReviewComment).isEqualTo("needs senior eyes")
            assertThat(dbItem.observedPriceMinor).isEqualTo(999L)
            assertThat(dbItem.observedPriceCurrency).isEqualTo("USD".toCurrencyUnit())
            assertThat(dbItem.observedCaseSize).isEqualTo(2L)
            assertThat(dbItem.noMatchReason).isNull()
            assertThat(dbItem.noPriceReason).isNull()

            val dbAudit = MsrpReviewAuditQueries.findByToken(session, auditToken)!!
            assertThat(dbAudit.hasEscalatedItems).isTrue()
        }
        assertThat(jobPublisher.publishedJobs<MsrpAuditAdvancementJob>())
            .containsExactly(MsrpAuditAdvancementJob(auditToken = auditToken))
    }

    @Test
    fun `unknown item token is rejected with 400`() {
        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = Token.generate<MSRP_REVIEW_ITEM>().id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
            )
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `non-escalated item with no decision is rejected with 400`() {
        val token = pendingTokens.first()

        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(token = token.id, initialReviewComment = "missing decision"),
            )
        }.isInstanceOf(ApiException::class.java)

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, token)
            assertThat(dbItem.initialReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `a single bad item rejects the whole request without persisting the valid items`() {
        val (validToken, badToken) = pendingTokens

        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = validToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
                // No decision set -> rejects the whole request.
                MsrpReviewItem(token = badToken.id),
            )
        }.isInstanceOf(ApiException::class.java)

        transactor.callPrimaryReadOnly { session ->
            val dbItemsByToken = MsrpReviewItemQueries
                .findByTokens(session, listOf(validToken, badToken))
                .associateBy { it.token }
            assertThat(dbItemsByToken.getValue(validToken).initialReviewCompletedAt).isNull()
            assertThat(dbItemsByToken.getValue(badToken).initialReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `amazon-sourced item persists Brand Match, option source, and ops-edit overwrite`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedItem = reviewer.claimItemsForInitialReviewResponse(clock.currentDateTime().withTimeAtStartOfDay())
            .msrpReviewItems
            .single { it.token == amazonToken.id }
        assertThat(claimedItem.productOptions.single().source).isEqualTo(MispricingIssueSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                observedPrice = FaireMoney(amountCents = 1234L, currency = "USD"),
                observedCaseSize = 6L,
                brandMatchOutcome = MsrpReviewItemTestHelper.BRAND_MATCH_NOT_CONFIRMED_OUTCOME,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isFalse()
                assertThat(brandMatchReason)
                    .isEqualTo(MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY)
            }
        }

        val detailItem = reviewer.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)
            .msrpReviewItems
            .single { it.token == amazonToken.id }
        with(detailItem) {
            assertThat(brandMatchOutcome).isEqualTo(MsrpReviewItemTestHelper.BRAND_MATCH_NOT_CONFIRMED_OUTCOME)
            assertThat(productOptions.single().source).isEqualTo(MispricingIssueSource.AMAZON)
        }

        reviewer.submitEscalatedReview(
            MsrpReviewItem(
                token = amazonToken.id,
                observedPrice = FaireMoney(amountCents = 1234L, currency = "USD"),
                observedCaseSize = 6L,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                opsComment = "correcting Brand Match",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `initial review confirmed Brand Match stores true with a null reason and reads back as CONFIRMED`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
            }
        }

        val detailItem = reviewer.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)
            .msrpReviewItems
            .single { it.token == amazonToken.id }
        assertThat(detailItem.brandMatchOutcome)
            .isEqualTo(MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED)
    }

    @Test
    fun `non-amazon item submits successfully with no Brand Match fields`() {
        val nonAmazonToken = pendingTokens.first()

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = nonAmazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, nonAmazonToken)
            with(dbItem) {
                assertThat(initialReviewCompletedAt).isNotNull()
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `mixed-source audit gates Brand Match per item and submits the batch together`() {
        val amazonToken = pendingTokens[0]
        val nonAmazonToken = pendingTokens[1]
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        val claimedItems = reviewer.claimItemsForInitialReviewResponse(clock.currentDateTime().withTimeAtStartOfDay())
            .msrpReviewItems
            .associateBy { it.token!!.toToken<MSRP_REVIEW_ITEM>() }
        assertThat(claimedItems.getValue(amazonToken).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.AMAZON)
        assertThat(claimedItems.getValue(nonAmazonToken).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.BRAND_WEBSITE)

        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = amazonToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
                MsrpReviewItem(
                    token = nonAmazonToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a Brand Match answer.")

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
            MsrpReviewItem(
                token = nonAmazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItemsByToken = MsrpReviewItemQueries
                .findByTokens(session, listOf(amazonToken, nonAmazonToken))
                .associateBy { it.token }
            with(dbItemsByToken.getValue(amazonToken)) {
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
                assertThat(initialReviewCompletedAt).isNotNull()
            }
            with(dbItemsByToken.getValue(nonAmazonToken)) {
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
                assertThat(initialReviewCompletedAt).isNotNull()
            }
        }
    }

    @Test
    fun `explicit UNKNOWN Brand Match outcome is rejected on Amazon-sourced items`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = amazonToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
                ),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a Brand Match answer.")
    }

    @Test
    fun `unknown Brand Match outcome is persisted as null when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914, value = false)
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `resetting initial review clears Brand Match and requires a new answer on resubmit`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItemTestHelper.BRAND_MATCH_NOT_CONFIRMED_OUTCOME,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                isEscalated = true,
                initialReviewComment = "needs another look",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isFalse()
                assertThat(brandMatchReason)
                    .isEqualTo(MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY)
                assertThat(sellerName).isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)
            }
        }

        reviewer.submitEscalatedReview(
            MsrpReviewItem(
                token = amazonToken.id,
                opsComment = "send it back for a fresh initial review",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
                assertThat(sellerName).isNull()
                assertThat(initialReviewCompletedAt).isNull()
            }
        }

        reviewer.claimItemsForInitialReviewResponse(clock.currentDateTime().withTimeAtStartOfDay())
        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = amazonToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                ),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a Brand Match answer.")
    }

    @Test
    fun `amazon-sourced item submits without Brand Match when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914, value = false)
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(initialReviewCompletedAt).isNotNull()
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
            }
        }
    }

    @Test
    fun `Amazon-sourced item without a sellerName is rejected`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = amazonToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                ),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a non-blank Seller Name.")

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(initialReviewCompletedAt).isNull()
                assertThat(sellerName).isNull()
            }
        }
    }

    @Test
    fun `Amazon-sourced item with a sellerName is accepted`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(sellerName).isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)
                assertThat(initialReviewCompletedAt).isNotNull()
            }
        }
    }

    @Test
    fun `Amazon-sourced item submits without a sellerName when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_SELLER_NAME_260916, value = false)
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(initialReviewCompletedAt).isNotNull()
                assertThat(sellerName).isNull()
            }
        }
    }

    @Test
    fun `resetInitialReviewAsOpsUser clears sellerName so a resubmit without it is rejected`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)

        reviewer.submitInitialReview(
            MsrpReviewItem(
                token = amazonToken.id,
                isEscalated = true,
                initialReviewComment = "needs another look",
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewItemQueries.findByToken(session, amazonToken).sellerName)
                .isEqualTo(MsrpReviewItemTestHelper.SELLER_NAME)
        }

        reviewer.submitEscalatedReview(
            MsrpReviewItem(
                token = amazonToken.id,
                opsComment = "send it back for another initial review",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, amazonToken)
            with(dbItem) {
                assertThat(sellerName).isNull()
                assertThat(initialReviewCompletedAt).isNull()
                assertThat(initialReviewerToken).isNull()
            }
        }

        reviewer.claimItemsForInitialReviewResponse(clock.currentDateTime().withTimeAtStartOfDay())

        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = amazonToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                ),
            )
        }.isBadRequest("MSRP review item $amazonToken is Amazon-sourced and requires a non-blank Seller Name.")
    }

    @Test
    fun `Amazon-sourced item with sellerName over 255 characters is rejected`() {
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)
        assertOverlongSellerNameRejected(amazonToken)
    }

    @Test
    fun `Amazon-sourced item with sellerName over 255 characters is rejected when the requirement is off`() {
        settingsMutator.writeSingleValue(setting = REQUIRE_AMAZON_SELLER_NAME_260916, value = false)
        val amazonToken = pendingTokens.first()
        msrpReviewItemTestHelper.setItemPriceSource(amazonToken, ProductUniverseProductOptionPriceSource.AMAZON)
        assertOverlongSellerNameRejected(amazonToken)
    }

    @Test
    fun `non-Amazon item with sellerName over 255 characters is rejected`() {
        assertOverlongSellerNameRejected(pendingTokens.first())
    }

    private fun assertOverlongSellerNameRejected(itemToken: Token<MSRP_REVIEW_ITEM>) {
        assertThatThrownBy {
            reviewer.submitInitialReview(
                MsrpReviewItem(
                    token = itemToken.id,
                    noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                    sellerName = "x".repeat(256),
                ),
            )
        }.isBadRequest("sellerName must not exceed 255 characters")

        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            with(dbItem) {
                assertThat(initialReviewCompletedAt).isNull()
                assertThat(sellerName).isNull()
            }
        }
    }
}

package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.api.isBadRequest
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemAmazonSourceResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewSubmissionValidator
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewSubmissionValidatorTest {
    private val token = "test-token"
    private val exactlyOneDecisionMessage =
        "MSRP review item $token must have exactly one of the following: " +
            "no match reason, no price reason, or both price and case size."
    private val incompletePriceMessage =
        "MSRP review item $token has incomplete fields: both a price amount with a " +
            "valid currency and a case size are required."
    private val noOpsCommentMessage =
        "MSRP review item $token has no review fields; a non-blank opsComment is required."
    private val conflictingOutcomesMessage =
        "MSRP review item $token has conflicting outcomes: at most one of a no match reason, " +
            "a no price reason, or a price or case size may be present."
    private val missingInitialCommentMessage =
        "Escalated MSRP review item $token requires a non-blank initial reviewer comment."
    private val missingQaCommentMessage =
        "Escalated MSRP review item $token requires a non-blank QA reviewer comment."

    private val session = mockk<ReadSession>()
    private val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
    private val reviewerToken = Token.generate<USER>()
    private val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()

    @Test
    fun `no-match reason alone passes validation`() {
        assertBatchCompletedPasses(
            MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
        )
    }

    @Test
    fun `no-price reason alone passes validation`() {
        assertBatchCompletedPasses(
            MsrpReviewItem(
                token = token,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER,
            ),
        )
    }

    @Test
    fun `complete price and case-size decision alone passes validation`() {
        assertBatchCompletedPasses(
            MsrpReviewItem(
                token = token,
                observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
                observedCaseSize = 6L,
            ),
        )
    }

    @Test
    fun `no-match reason coexisting with a complete price decision is rejected`() {
        assertBatchCompletedRejected(
            MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
                observedCaseSize = 6L,
            ),
            exactlyOneDecisionMessage,
        )
    }

    @Test
    fun `no-price reason coexisting with a complete price decision is rejected`() {
        assertBatchCompletedRejected(
            MsrpReviewItem(
                token = token,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER,
                observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
                observedCaseSize = 6L,
            ),
            exactlyOneDecisionMessage,
        )
    }

    @Test
    fun `non-escalated item with two reason decisions is rejected`() {
        assertBatchCompletedRejected(
            MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER,
            ),
            exactlyOneDecisionMessage,
        )
    }

    @Test
    fun `item carrying both reasons and a complete price decision is rejected`() {
        assertBatchCompletedRejected(
            MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER,
                observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
                observedCaseSize = 6L,
            ),
            exactlyOneDecisionMessage,
        )
    }

    @Test
    fun `decision with an incomplete observed price is rejected`() {
        assertBatchCompletedRejected(
            MsrpReviewItem(
                token = token,
                // observedPrice is present but missing amountCents, so the price pair is incomplete.
                observedPrice = FaireMoney(currency = "USD"),
                observedCaseSize = 6L,
            ),
            incompletePriceMessage,
        )
    }

    @Test
    fun `case size without a price is rejected as incomplete`() {
        assertBatchCompletedRejected(
            MsrpReviewItem(
                token = token,
                observedCaseSize = 6L,
            ),
            incompletePriceMessage,
        )
    }

    @Test
    fun `escalated item with conflicting outcomes is rejected in both review stages`() {
        val reviewItem = MsrpReviewItem(
            token = token,
            isEscalated = true,
            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
            observedCaseSize = 6L,
            initialReviewComment = "Escalating for review",
            qaReviewComment = "Escalating for review",
        )
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(listOf(reviewItem))
        }.isBadRequest(conflictingOutcomesMessage)
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(listOf(reviewItem))
        }.isBadRequest(conflictingOutcomesMessage)
    }

    @Test
    fun `escalated initial-review item with a comment and no review fields passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        initialReviewComment = "Escalating for review",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `escalated initial-review item with a comment and a single incomplete outcome passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        observedCaseSize = 6L,
                        initialReviewComment = "Escalating for review",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `escalated initial-review item without an initial reviewer comment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                    ),
                ),
            )
        }.isBadRequest(missingInitialCommentMessage)
    }

    @Test
    fun `escalated initial-review item with a blank initial reviewer comment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        initialReviewComment = "   ",
                    ),
                ),
            )
        }.isBadRequest(missingInitialCommentMessage)
    }

    @Test
    fun `escalated qa-review item with a comment and no review fields passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        qaReviewComment = "Escalating for review",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `escalated qa-review item with a comment and a single incomplete outcome passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        observedCaseSize = 6L,
                        qaReviewComment = "Escalating for review",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `escalated qa-review item without a qa reviewer comment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                    ),
                ),
            )
        }.isBadRequest(missingQaCommentMessage)
    }

    @Test
    fun `escalated qa-review item with a blank qa reviewer comment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        qaReviewComment = "   ",
                    ),
                ),
            )
        }.isBadRequest(missingQaCommentMessage)
    }

    @Test
    fun `unique review item tokens pass uniqueness validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewItemsAreUnique(
                listOf(
                    MsrpReviewItem(token = Token.generate<MSRP_REVIEW_ITEM>().id),
                    MsrpReviewItem(token = Token.generate<MSRP_REVIEW_ITEM>().id),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `duplicate review item tokens are rejected`() {
        val duplicatedToken = Token.generate<MSRP_REVIEW_ITEM>().id
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewItemsAreUnique(
                listOf(
                    MsrpReviewItem(token = duplicatedToken),
                    MsrpReviewItem(token = duplicatedToken),
                ),
            )
        }.isBadRequest("MSRP review item $duplicatedToken is duplicated in the submission")
    }

    @Test
    fun `review item without a token fails uniqueness validation`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewItemsAreUnique(
                listOf(MsrpReviewItem()),
            )
        }.isBadRequest("MSRP review item token is required")
    }

    @Test
    fun `initial review submittable item passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to submittableInitialReviewItem()),
                reviewerToken = reviewerToken,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `initial review item missing from the loaded items is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken was not found")
    }

    @Test
    fun `initial review item already submitted is rejected`() {
        val dbReviewItem = submittableInitialReviewItem()
        every { dbReviewItem.initialReviewCompletedAt } returns FAIRE_EPOCH

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken has already been submitted")
    }

    @Test
    fun `initial review item assigned to another reviewer is rejected`() {
        val dbReviewItem = submittableInitialReviewItem()
        every { dbReviewItem.initialReviewerToken } returns Token.generate()

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken is not assigned to this reviewer")
    }

    @Test
    fun `initial review item that is currently escalated is rejected`() {
        val dbReviewItem = submittableInitialReviewItem()
        every { dbReviewItem.isCurrentlyEscalated() } returns true

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken has already been escalated")
    }

    @Test
    fun `initial review items from different audits are rejected`() {
        val token1 = Token.generate<MSRP_REVIEW_ITEM>()
        val token2 = Token.generate<MSRP_REVIEW_ITEM>()

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(token1, token2),
                dbReviewItemsByToken = mapOf(
                    token1 to submittableInitialReviewItem(auditToken = Token.generate()),
                    token2 to submittableInitialReviewItem(auditToken = Token.generate()),
                ),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("All submitted review items must belong to the same audit")
    }

    @Test
    fun `qa review submittable item passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to submittableQaReviewItem()),
                reviewerToken = reviewerToken,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `qa review item missing from the loaded items is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken was not found")
    }

    @Test
    fun `qa review item that does not require qa review is rejected`() {
        val dbReviewItem = submittableQaReviewItem()
        every { dbReviewItem.qaReviewRequired } returns false

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken does not require QA review")
    }

    @Test
    fun `qa review item already qa reviewed is rejected`() {
        val dbReviewItem = submittableQaReviewItem()
        every { dbReviewItem.qaReviewCompletedAt } returns FAIRE_EPOCH

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken has already been QA reviewed")
    }

    @Test
    fun `qa review item assigned to another reviewer is rejected`() {
        val dbReviewItem = submittableQaReviewItem()
        every { dbReviewItem.qaReviewerToken } returns Token.generate()

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken is not assigned to this QA reviewer")
    }

    @Test
    fun `qa review item that is currently escalated is rejected`() {
        val dbReviewItem = submittableQaReviewItem()
        every { dbReviewItem.isCurrentlyEscalated() } returns true

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(reviewItemToken),
                dbReviewItemsByToken = mapOf(reviewItemToken to dbReviewItem),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("MSRP review item $reviewItemToken is currently escalated")
    }

    @Test
    fun `qa review items from different audits are rejected`() {
        val token1 = Token.generate<MSRP_REVIEW_ITEM>()
        val token2 = Token.generate<MSRP_REVIEW_ITEM>()

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(token1, token2),
                dbReviewItemsByToken = mapOf(
                    token1 to submittableQaReviewItem(auditToken = Token.generate()),
                    token2 to submittableQaReviewItem(auditToken = Token.generate()),
                ),
                reviewerToken = reviewerToken,
            )
        }.isBadRequest("All submitted review items must belong to the same audit")
    }

    @Test
    fun `edit submittable items from the same audit pass validation`() {
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val token1 = Token.generate<MSRP_REVIEW_ITEM>()
        val token2 = Token.generate<MSRP_REVIEW_ITEM>()

        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewEditItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(token1, token2),
                dbReviewItemsByToken = mapOf(
                    token1 to dbItemWithAudit(auditToken),
                    token2 to dbItemWithAudit(auditToken),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `edit item token not found in db is rejected`() {
        val token1 = Token.generate<MSRP_REVIEW_ITEM>()

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewEditItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(token1),
                dbReviewItemsByToken = mapOf(),
            )
        }.isBadRequest("MSRP review item $token1 was not found")
    }

    @Test
    fun `edit items from different audits are rejected`() {
        val token1 = Token.generate<MSRP_REVIEW_ITEM>()
        val token2 = Token.generate<MSRP_REVIEW_ITEM>()

        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewEditItemsAreSubmittable(
                session = session,
                reviewItemTokens = listOf(token1, token2),
                dbReviewItemsByToken = mapOf(
                    token1 to dbItemWithAudit(Token.generate()),
                    token2 to dbItemWithAudit(Token.generate()),
                ),
            )
        }.isBadRequest("All submitted review items must belong to the same audit")
    }

    @Test
    fun `ops-edit comment-only item with a non-blank opsComment passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        opsComment = "This price looks correct",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `ops-edit mixed batch with a review-decision item and a comment-only item passes validation`() {
        val otherToken = Token.generate<MSRP_REVIEW_ITEM>().id
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                    ),
                    MsrpReviewItem(
                        token = otherToken,
                        opsComment = "Looks correct, no changes needed",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `ops-edit comment-only item with a null opsComment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                    ),
                ),
            )
        }.isBadRequest(noOpsCommentMessage)
    }

    @Test
    fun `ops-edit comment-only item with a blank opsComment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        opsComment = "   ",
                    ),
                ),
            )
        }.isBadRequest(noOpsCommentMessage)
    }

    @Test
    fun `ops-edit item with an unknown no-match reason and no opsComment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_UNKNOWN,
                    ),
                ),
            )
        }.isBadRequest(noOpsCommentMessage)
    }

    @Test
    fun `ops-edit Brand-Match-only item with a comment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                        opsComment = "confirming brand match",
                    ),
                ),
            )
        }.isBadRequest(exactlyOneDecisionMessage)
    }

    @Test
    fun `ops-edit Brand Match outcome without a decision is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY,
                        opsComment = "not the brand",
                    ),
                ),
            )
        }.isBadRequest(exactlyOneDecisionMessage)
    }

    @Test
    fun `ops-edit Brand Match with a complete decision passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                        brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `ops-edit unknown Brand Match outcome with a comment is treated as comment-only`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
                        opsComment = "send it back",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `Brand Match confirmed outcome with a complete decision passes validation`() {
        assertBatchCompletedPasses(
            MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
            ),
        )
    }

    @Test
    fun `Brand Match not-confirmed outcome with a complete decision passes validation`() {
        assertBatchCompletedPasses(
            MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY,
            ),
        )
    }

    @Test
    fun `amazon-sourced item without a Brand Match answer is rejected`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatThrownBy {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = false,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.isBadRequest(
                "MSRP review item $reviewItemToken is Amazon-sourced and requires a Brand Match answer.",
            )
        }
    }

    @Test
    fun `amazon-sourced item with explicit UNKNOWN Brand Match outcome is rejected`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatThrownBy {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                            brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = false,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.isBadRequest(
                "MSRP review item $reviewItemToken is Amazon-sourced and requires a Brand Match answer.",
            )
        }
    }

    @Test
    fun `amazon-sourced item with a Brand Match outcome passes validation`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatCode {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                            brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = false,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `amazon-sourced item without a Brand Match answer passes when the requirement is off`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatCode {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = false,
                    requireSellerName = false,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `amazon-source context is never evaluated when both requirements are off`() {
        val neverEvaluatedContext = lazy<MsrpReviewItemAmazonSourceResolver.AmazonSourceContext> {
            error("Amazon-source context should not be evaluated when both gating settings are off")
        }

        assertThatCode {
            MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                reviewItems = listOf(MsrpReviewItem(token = reviewItemToken.id)),
                reviewItemTokens = listOf(reviewItemToken),
                requireBrandMatchOutcome = false,
                requireSellerName = false,
                exemptEscalatedItems = true,
                amazonSourceContext = neverEvaluatedContext,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `non-amazon-sourced item without a Brand Match answer passes validation`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.BRAND_WEBSITE) {
            assertThatCode {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = false,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `escalated amazon-sourced item without a Brand Match answer passes validation`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatCode {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            isEscalated = true,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = false,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `non-exempt escalated amazon-sourced item without a Brand Match answer is rejected`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatThrownBy {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                            isEscalated = true,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = false,
                    exemptEscalatedItems = false,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.isBadRequest(
                "MSRP review item $reviewItemToken is Amazon-sourced and requires a Brand Match answer.",
            )
        }
    }

    private fun assertBatchCompletedPasses(reviewItem: MsrpReviewItem) {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(listOf(reviewItem))
        }.doesNotThrowAnyException()
        assertThatCode {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(listOf(reviewItem))
        }.doesNotThrowAnyException()
    }

    private fun assertBatchCompletedRejected(reviewItem: MsrpReviewItem, message: String) {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(listOf(reviewItem))
        }.isBadRequest(message)
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(listOf(reviewItem))
        }.isBadRequest(message)
    }

    private fun submittableInitialReviewItem(
        auditToken: Token<MSRP_REVIEW_AUDIT> = this.auditToken,
    ) = mockk<DbMsrpReviewItem> {
        every { initialReviewCompletedAt } returns null
        every { initialReviewerToken } returns reviewerToken
        every { isCurrentlyEscalated() } returns false
        every { this@mockk.auditToken } returns auditToken
    }

    private fun submittableQaReviewItem(
        auditToken: Token<MSRP_REVIEW_AUDIT> = this.auditToken,
    ) = mockk<DbMsrpReviewItem> {
        every { qaReviewRequired } returns true
        every { qaReviewCompletedAt } returns null
        every { qaReviewerToken } returns reviewerToken
        every { isCurrentlyEscalated() } returns false
        every { this@mockk.auditToken } returns auditToken
    }

    private fun dbItemWithAudit(auditToken: Token<MSRP_REVIEW_AUDIT>) = mockk<DbMsrpReviewItem> {
        every { this@mockk.auditToken } returns auditToken
    }
}

package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.api.isBadRequest
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemAmazonSourceResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewSubmissionValidator
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewSubmissionValidatorSellerNameTest {
    private val token = "test-token"
    private val exactlyOneDecisionMessage =
        "MSRP review item $token must have exactly one of the following: " +
            "no match reason, no price reason, or both price and case size."
    private val sellerNameTooLongMessage = "sellerName must not exceed 255 characters"

    private val session = mockk<ReadSession>()
    private val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()

    @Test
    fun `ops-edit Seller-Name-only item with a comment is rejected`() {
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                        opsComment = "updating seller name",
                    ),
                ),
            )
        }.isBadRequest(exactlyOneDecisionMessage)
    }

    @Test
    fun `ops-edit Seller Name with a complete decision passes validation`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                        sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `ops-edit whitespace-only sellerName with a comment is treated as comment-only`() {
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        sellerName = "   ",
                        opsComment = "send it back",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `Amazon-sourced item with a blank sellerName is rejected`() {
        assertSellerNameRejected(MsrpReviewItem(token = reviewItemToken.id))
    }

    @Test
    fun `Amazon-sourced item with a whitespace-only sellerName is rejected`() {
        assertSellerNameRejected(MsrpReviewItem(token = reviewItemToken.id, sellerName = "   "))
    }

    @Test
    fun `Amazon-sourced item with a non-blank sellerName passes validation`() {
        assertSellerNamePasses(
            MsrpReviewItem(token = reviewItemToken.id, sellerName = MsrpReviewItemTestHelper.SELLER_NAME),
        )
    }

    @Test
    fun `Amazon-sourced item without a sellerName passes when the requirement is off`() {
        assertSellerNamePasses(
            MsrpReviewItem(token = reviewItemToken.id),
            requireAmazonSellerName = false,
        )
    }

    @Test
    fun `non-Amazon item without a sellerName passes validation`() {
        assertSellerNamePasses(
            MsrpReviewItem(token = reviewItemToken.id),
            ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
    }

    @Test
    fun `escalated Amazon-sourced item without a sellerName passes validation`() {
        assertSellerNamePasses(MsrpReviewItem(token = reviewItemToken.id, isEscalated = true))
    }

    @Test
    fun `non-exempt escalated Amazon-sourced item without a sellerName is rejected`() {
        assertSellerNameRejected(
            MsrpReviewItem(
                token = reviewItemToken.id,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                isEscalated = true,
            ),
            exemptEscalatedItems = false,
        )
    }

    @Test
    fun `mixed-source item with any Amazon option requires a non-blank sellerName`() {
        assertSellerNameRejected(
            MsrpReviewItem(token = reviewItemToken.id),
            ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            ProductUniverseProductOptionPriceSource.AMAZON,
        )
    }

    @Test
    fun `amazon-sourced item with Brand Match but no sellerName is rejected when both requirements are on`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatThrownBy {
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
                    requireSellerName = true,
                    exemptEscalatedItems = true,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.isBadRequest(amazonSellerNameRequiredMessage(reviewItemToken))
        }
    }

    @Test
    fun `amazon-sourced item with sellerName but no Brand Match is rejected when both requirements are on`() {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, ProductUniverseProductOptionPriceSource.AMAZON) {
            assertThatThrownBy {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(
                        MsrpReviewItem(
                            token = reviewItemToken.id,
                            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                            sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                        ),
                    ),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = true,
                    requireSellerName = true,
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
    fun `sellerName of 255 characters with a complete decision passes validation`() {
        assertSellerNameLengthAccepted("x".repeat(255))
    }

    @Test
    fun `sellerName over 255 characters is rejected`() {
        assertSellerNameLengthRejected("x".repeat(256))
    }

    @Test
    fun `sellerName over 255 characters is rejected on an escalated item`() {
        val sellerName = "x".repeat(256)
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        initialReviewComment = "needs another look",
                        sellerName = sellerName,
                    ),
                ),
            )
        }.isBadRequest(sellerNameTooLongMessage)
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(
                listOf(
                    MsrpReviewItem(
                        token = token,
                        isEscalated = true,
                        qaReviewComment = "needs another look",
                        sellerName = sellerName,
                    ),
                ),
            )
        }.isBadRequest(sellerNameTooLongMessage)
    }

    private fun amazonSellerNameRequiredMessage(token: Token<MSRP_REVIEW_ITEM>): String =
        "MSRP review item $token is Amazon-sourced and requires a non-blank Seller Name."

    private fun assertSellerNamePasses(
        reviewItem: MsrpReviewItem,
        vararg sources: ProductUniverseProductOptionPriceSource =
            arrayOf(ProductUniverseProductOptionPriceSource.AMAZON),
        requireAmazonSellerName: Boolean = true,
        exemptEscalatedItems: Boolean = true,
    ) {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, *sources) {
            assertThatCode {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(reviewItem),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = false,
                    requireSellerName = requireAmazonSellerName,
                    exemptEscalatedItems = exemptEscalatedItems,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.doesNotThrowAnyException()
        }
    }

    private fun assertSellerNameRejected(
        reviewItem: MsrpReviewItem,
        vararg sources: ProductUniverseProductOptionPriceSource =
            arrayOf(ProductUniverseProductOptionPriceSource.AMAZON),
        requireAmazonSellerName: Boolean = true,
        exemptEscalatedItems: Boolean = true,
    ) {
        MsrpReviewTestFixtures.withItemPriceSource(reviewItemToken, *sources) {
            assertThatThrownBy {
                MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                    reviewItems = listOf(reviewItem),
                    reviewItemTokens = listOf(reviewItemToken),
                    requireBrandMatchOutcome = false,
                    requireSellerName = requireAmazonSellerName,
                    exemptEscalatedItems = exemptEscalatedItems,
                    amazonSourceContext = lazy {
                        MsrpReviewItemAmazonSourceResolver.fetchContext(session, listOf(reviewItemToken))
                    },
                )
            }.isBadRequest(amazonSellerNameRequiredMessage(reviewItemToken))
        }
    }

    private fun assertSellerNameLengthAccepted(sellerName: String) {
        val reviewItem = MsrpReviewItem(
            token = token,
            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            sellerName = sellerName,
        )
        assertThatCode {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(listOf(reviewItem))
        }.doesNotThrowAnyException()
        assertThatCode {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(listOf(reviewItem))
        }.doesNotThrowAnyException()
        assertThatCode {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(listOf(reviewItem))
        }.doesNotThrowAnyException()
    }

    private fun assertSellerNameLengthRejected(sellerName: String) {
        val reviewItem = MsrpReviewItem(
            token = token,
            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            sellerName = sellerName,
        )
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(listOf(reviewItem))
        }.isBadRequest(sellerNameTooLongMessage)
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateQaReviewBatchCompleted(listOf(reviewItem))
        }.isBadRequest(sellerNameTooLongMessage)
        assertThatThrownBy {
            MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(listOf(reviewItem))
        }.isBadRequest(sellerNameTooLongMessage)
    }
}

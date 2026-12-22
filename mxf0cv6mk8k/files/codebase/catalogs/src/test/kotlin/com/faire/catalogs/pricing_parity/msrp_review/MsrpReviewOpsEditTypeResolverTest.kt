package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.api.isBadRequest
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.DE_ESCALATE_WITH_COMMENT
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.DE_ESCALATE_WITH_REVIEW
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.EDIT_REVIEW
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditTypeResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOpsEditTypeResolverTest {

    private val token = "msrp-review-item-token"

    @Test
    fun `escalated item with no-match reason resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with no-price reason resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER,
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with observed price resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with observed case size resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                observedCaseSize = 6L,
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with no review fields resolves to DE_ESCALATE_WITH_COMMENT`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                opsComment = "Price looks correct",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_COMMENT)
    }

    @Test
    fun `escalated item with unknown no-match reason treats it as no review field and resolves to DE_ESCALATE_WITH_COMMENT`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_UNKNOWN,
                opsComment = "Escalation comment",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_COMMENT)
    }

    @Test
    fun `escalated item with unknown no-price reason treats it as no review field and resolves to DE_ESCALATE_WITH_COMMENT`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_UNKNOWN,
                opsComment = "Escalation comment",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_COMMENT)
    }

    @Test
    fun `escalated item with Brand Match confirmation resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
                opsComment = "confirming brand match",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with a not-confirmed Brand Match outcome resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY,
                opsComment = "not the brand",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with unknown Brand Match outcome treats it as no ops review field and resolves to DE_ESCALATE_WITH_COMMENT`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
                opsComment = "send it back",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_COMMENT)
    }

    @Test
    fun `escalated item with Brand Match and a complete decision resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
                brandMatchOutcome = MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with Seller Name only resolves to DE_ESCALATE_WITH_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                sellerName = MsrpReviewItemTestHelper.SELLER_NAME,
                opsComment = "updating seller name",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_REVIEW)
    }

    @Test
    fun `escalated item with whitespace-only sellerName treats it as no ops review field and resolves to DE_ESCALATE_WITH_COMMENT`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                sellerName = "   ",
                opsComment = "send it back",
            ),
            isCurrentlyEscalated = true,
        )

        assertThat(result).isEqualTo(DE_ESCALATE_WITH_COMMENT)
    }

    @Test
    fun `non-escalated item with no-match reason resolves to EDIT_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            ),
            isCurrentlyEscalated = false,
        )

        assertThat(result).isEqualTo(EDIT_REVIEW)
    }

    @Test
    fun `non-escalated item with no-price reason resolves to EDIT_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_OTHER,
            ),
            isCurrentlyEscalated = false,
        )

        assertThat(result).isEqualTo(EDIT_REVIEW)
    }

    @Test
    fun `non-escalated item with observed price resolves to EDIT_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                observedPrice = FaireMoney(amountCents = 1000L, currency = "USD"),
            ),
            isCurrentlyEscalated = false,
        )

        assertThat(result).isEqualTo(EDIT_REVIEW)
    }

    @Test
    fun `non-escalated item with observed case size resolves to EDIT_REVIEW`() {
        val result = MsrpReviewOpsEditTypeResolver.resolve(
            submittedItem = MsrpReviewItem(
                token = token,
                observedCaseSize = 6L,
            ),
            isCurrentlyEscalated = false,
        )

        assertThat(result).isEqualTo(EDIT_REVIEW)
    }

    @Test
    fun `non-escalated item with no review fields throws bad request`() {
        assertThatThrownBy {
            MsrpReviewOpsEditTypeResolver.resolve(
                submittedItem = MsrpReviewItem(
                    token = token,
                    opsComment = "Some comment",
                ),
                isCurrentlyEscalated = false,
            )
        }.isBadRequest(
            "MSRP review item $token cannot be edited: " +
                "a non-escalated item must include a complete review decision.",
        )
    }

    @Test
    fun `de-escalation edit types are flagged as de-escalations`() {
        assertThat(DE_ESCALATE_WITH_REVIEW.isDeEscalation).isTrue()
        assertThat(DE_ESCALATE_WITH_COMMENT.isDeEscalation).isTrue()
    }

    @Test
    fun `editing a non-escalated review is not a de-escalation`() {
        assertThat(EDIT_REVIEW.isDeEscalation).isFalse()
    }
}

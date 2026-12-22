package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForQaReviewResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItemProductOption

/**
 * Hard-coded, request-independent fixture builders backing the remaining stub MSRP review read
 * actions. As real persistence lands for each action, it drops its call here and wires in the
 * real service call.
 *
 * The values are intentionally varied to exercise every UI branch the FE will render — state
 * badges, escalation indicators, paused indicators, reviewer columns, "no match" / "no price"
 * rendering, per-option price divergence, comments at the proto's 255-char cap, multi-page
 * pagination, and empty states.
 */
internal object MsrpReviewFakeFixtures {
    private const val QA_REVIEW_AUDIT_TOKEN = "msrp_audit_qa_001"
    private const val QA_REVIEW_BRAND_TOKEN = "b_saguaro_studio"
    private const val QA_REVIEW_BRAND_NAME = "Saguaro Studio"
    private const val QA_REVIEW_BRAND_URL = "https://saguarostudio.example.com"

    /** A 255-character comment used to exercise the proto's documented 255-char cap. */
    private val LONG_COMMENT = buildString {
        append("Reviewer notes: ")
        repeat(239) { append('a') }
    }

    private val USD_2495 = FaireMoney(amountCents = 2_495L, currency = "USD")
    private val USD_2999 = FaireMoney(amountCents = 2_999L, currency = "USD")
    private val USD_3999 = FaireMoney(amountCents = 3_999L, currency = "USD")
    private val USD_4995 = FaireMoney(amountCents = 4_995L, currency = "USD")

    fun claimMsrpItemsForQaReviewResponse(): ClaimMsrpItemsForQaReviewResponse {
        return ClaimMsrpItemsForQaReviewResponse(
            msrpReviewItems = qaReviewItems(),
            brandName = QA_REVIEW_BRAND_NAME,
            brandToken = QA_REVIEW_BRAND_TOKEN,
            brandUrl = QA_REVIEW_BRAND_URL,
            auditToken = QA_REVIEW_AUDIT_TOKEN,
            pageInAudit = 1L,
            totalPagesInAudit = 1L,
            reviewsCompletedToday = 4L,
        )
    }

    private fun qaReviewItems(): List<MsrpReviewItem> {
        val createdAt = 1_715_000_000_000L
        val initialReviewAssignedAt = 1_715_010_000_000L
        val initialReviewCompletedAt = 1_715_020_000_000L
        val initialReviewerToken = "u_initial_reviewer_qa_fixture"
        val initialReviewerName = "Riley Initial-Reviewer"

        // Price match — observedPrice equals the option's faireMsrpPrice.
        val priceMatch = MsrpReviewItem(
            token = "msrp_item_qa_001",
            auditToken = QA_REVIEW_AUDIT_TOKEN,
            productToken = "p_qa_match_001",
            productName = "Linen Apron",
            productOptions = listOf(
                MsrpReviewItemProductOption(
                    productOptionToken = "pro_qa_match_001_a",
                    productOptionName = "Natural",
                    faireMsrpPrice = USD_3999,
                ),
            ),
            initialReviewerToken = initialReviewerToken,
            initialReviewerName = initialReviewerName,
            initialReviewAssignedAt = initialReviewAssignedAt,
            initialReviewCompletedAt = initialReviewCompletedAt,
            initialReviewComment = "Match against brand source URL; no concerns.",
            observedPrice = USD_3999,
            observedCaseSize = 1L,
            createdAt = createdAt,
            updatedAt = initialReviewCompletedAt,
        )

        // Price mismatch — observedPrice differs from faireMsrpPrice.
        val priceMismatch = MsrpReviewItem(
            token = "msrp_item_qa_002",
            auditToken = QA_REVIEW_AUDIT_TOKEN,
            productToken = "p_qa_mismatch_001",
            productName = "Stoneware Mug",
            productOptions = listOf(
                MsrpReviewItemProductOption(
                    productOptionToken = "pro_qa_mismatch_001_a",
                    productOptionName = "12 oz — Speckled",
                    faireMsrpPrice = USD_2999,
                ),
            ),
            initialReviewerToken = initialReviewerToken,
            initialReviewerName = initialReviewerName,
            initialReviewAssignedAt = initialReviewAssignedAt,
            initialReviewCompletedAt = initialReviewCompletedAt,
            initialReviewComment = "Source listing shows lower price than Faire MSRP.",
            observedPrice = USD_2495,
            observedCaseSize = 1L,
            createdAt = createdAt,
            updatedAt = initialReviewCompletedAt,
        )

        // No-match — noMatchReason set, observedPrice unset.
        val noMatch = MsrpReviewItem(
            token = "msrp_item_qa_003",
            auditToken = QA_REVIEW_AUDIT_TOKEN,
            productToken = "p_qa_nomatch_001",
            productName = "Beeswax Candle",
            productOptions = listOf(
                MsrpReviewItemProductOption(
                    productOptionToken = "pro_qa_nomatch_001_a",
                    productOptionName = "8 oz — Honey",
                    faireMsrpPrice = USD_2495,
                ),
            ),
            initialReviewerToken = initialReviewerToken,
            initialReviewerName = initialReviewerName,
            initialReviewAssignedAt = initialReviewAssignedAt,
            initialReviewCompletedAt = initialReviewCompletedAt,
            initialReviewComment = "SKU on source page does not match Faire SKU.",
            noMatchReason = MsrpReviewItem.NoMatchReason.NO_MATCH_REASON_SKU,
            createdAt = createdAt,
            updatedAt = initialReviewCompletedAt,
        )

        // No-price — noPriceReason set, observedPrice unset, comment near 255-char cap.
        val noPrice = MsrpReviewItem(
            token = "msrp_item_qa_004",
            auditToken = QA_REVIEW_AUDIT_TOKEN,
            productToken = "p_qa_noprice_001",
            productName = "Cedar Cutting Board",
            productOptions = listOf(
                MsrpReviewItemProductOption(
                    productOptionToken = "pro_qa_noprice_001_a",
                    productOptionName = "Large — Live Edge",
                    faireMsrpPrice = USD_4995,
                ),
            ),
            initialReviewerToken = initialReviewerToken,
            initialReviewerName = initialReviewerName,
            initialReviewAssignedAt = initialReviewAssignedAt,
            initialReviewCompletedAt = initialReviewCompletedAt,
            initialReviewComment = LONG_COMMENT,
            noPriceReason = MsrpReviewItem.NoPriceReason.NO_PRICE_REASON_MULTIPLE_PRICES_EXIST,
            createdAt = createdAt,
            updatedAt = initialReviewCompletedAt,
        )

        return listOf(priceMatch, priceMismatch, noMatch, noPrice)
    }
}

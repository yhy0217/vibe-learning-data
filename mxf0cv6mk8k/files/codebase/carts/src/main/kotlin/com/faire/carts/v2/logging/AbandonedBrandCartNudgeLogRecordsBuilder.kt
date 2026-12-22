package com.faire.carts.v2.logging

import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest.NudgeType
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection
import com.faire.carts.v2.BrandCandidate
import com.faire.carts.v2.Candidate
import com.faire.carts.v2.FaireSourceCandidate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandPromoCollection
import java.time.Instant

internal data class AbandonedBrandCartNudgeLogInput(
    val retailerToken: Token<RETAILER>,
    val cartToken: Token<CART>,
    val brandCarts: List<BrandCart>,
    val brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
    val picks: Map<AbandonedBrandCartNudgeSelection, Candidate>,
    val shownCandidate: Candidate,
    val nudgeReturned: Boolean,
    val requestedAt: Instant,
)

internal data class AbandonedBrandCartNudgeLogRecords(
    val request: AbandonedBrandCartNudgeRequestRecord,
    val candidates: List<AbandonedBrandCartNudgeCandidateRecord>,
)

internal object AbandonedBrandCartNudgeLogRecordsBuilder {
    fun build(
        input: AbandonedBrandCartNudgeLogInput,
        nudgeRequestId: String,
    ): AbandonedBrandCartNudgeLogRecords {
        val shown = shownSelection(input.shownCandidate)
        val pickedBrandCartTokens = input.picks.mapValues { (_, candidate) -> brandCartTokens(candidate) }
        val request = AbandonedBrandCartNudgeRequestRecord(
            nudgeRequestId = nudgeRequestId,
            retailerToken = input.retailerToken.id,
            cartToken = input.cartToken.id,
            requestedAt = input.requestedAt,
            candidateCount = input.brandCarts.size,
            nudgeReturned = input.nudgeReturned,
            selectedType = shown.type,
            selectedBrandCartToken = shown.selectedBrandCartToken,
        )
        val candidates = input.brandCarts.map { brandCart ->
            candidateRecord(
                brandCart = brandCart,
                brandPromoCollections = input.brandPromoCollections,
                pickedBrandCartTokens = pickedBrandCartTokens,
                nudgeRequestId = nudgeRequestId,
                requestedAt = input.requestedAt,
            )
        }
        return AbandonedBrandCartNudgeLogRecords(request = request, candidates = candidates)
    }

    private fun shownSelection(shownCandidate: Candidate): ShownSelection {
        return when (shownCandidate) {
            is BrandCandidate -> ShownSelection(
                type = NudgeType.BRAND,
                selectedBrandCartToken = checkNotNull(shownCandidate.brandCart.token) { "brand cart has no token" },
            )
            is FaireSourceCandidate -> ShownSelection(
                type = NudgeType.FAIRE_SOURCE,
                selectedBrandCartToken = null,
            )
        }
    }

    private fun brandCartTokens(candidate: Candidate): Set<String> {
        return when (candidate) {
            is BrandCandidate -> setOf(checkNotNull(candidate.brandCart.token) { "brand cart has no token" })
            is FaireSourceCandidate -> candidate.constituentCarts.mapToSet {
                checkNotNull(it.token) { "brand cart has no token" }
            }
        }
    }

    private fun candidateRecord(
        brandCart: BrandCart,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
        pickedBrandCartTokens: Map<AbandonedBrandCartNudgeSelection, Set<String>>,
        nudgeRequestId: String,
        requestedAt: Instant,
    ): AbandonedBrandCartNudgeCandidateRecord {
        val brandToken = checkNotNull(brandCart.brandToken) { "brand cart has no brand token" }
        val brandCartToken = checkNotNull(brandCart.token) { "brand cart has no token" }
        val pickedBy = AbandonedBrandCartNudgeSelection.entries
            .filter { brandCartToken in pickedBrandCartTokens[it].orEmpty() }
            .map { it.name }
        return AbandonedBrandCartNudgeCandidateRecord(
            nudgeRequestId = nudgeRequestId,
            requestedAt = requestedAt,
            brandCartToken = brandCartToken,
            brandToken = brandToken,
            fulfilledByFaireBenefitsType = brandCart.fulfilledByFaireBenefitsType?.name,
            lastUpdatedByRetailerAt = brandCart.lastUpdatedByRetailerAt?.let(Instant::ofEpochMilli),
            lastItemAddedAt = brandCart.lastItemAddedAt?.let(Instant::ofEpochMilli),
            nudgeAcknowledgedAt = brandCart.nudgeAcknowledgedAt?.let(Instant::ofEpochMilli),
            promos = brandPromoCollections[brandToken.toToken<BRAND>()].orEmpty().map { it.toPromo() },
            pickedBy = pickedBy,
        )
    }

    private fun BrandPromoCollection.toPromo(): AbandonedBrandCartNudgePromo {
        return AbandonedBrandCartNudgePromo(
            program = (program ?: BrandPromoCollection.Program.PROGRAM_UNKNOWN).name,
            startedAt = startAt?.let(Instant::ofEpochMilli),
            endsAt = endAt?.let(Instant::ofEpochMilli),
            maxDiscountBps = promos.mapNotNull { it.discountBps }.maxOrNull(),
        )
    }

    private data class ShownSelection(
        val type: NudgeType,
        val selectedBrandCartToken: String?,
    )
}

package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Eligible
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_MIN_BRANDS
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.ERROR
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.POS_LINKED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_UNAVAILABLE
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksStage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Evaluates all eligibility and orderability gates before entity loading or DLV2 scoring, so suppressed retailers
 * never load candidate protos or invoke inference.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksEligibleCandidatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        request: CriticalRestocksRequest?,
        posLink: Result<CriticalRestocksPosLink>,
        dueScoreGate: Result<CriticalRestocksDueScoreGateResult>,
        purchaseGate: Result<CriticalRestocksPurchaseGateResult>,
        forSaleProducts: Result<CriticalRestocksForSaleProducts>,
        delistedProducts: Result<CriticalRestocksDelistedProducts>,
        cartProducts: Result<CriticalRestocksCartProducts>,
    ): CriticalRestocksEligibleCandidates {
        if (request == null) return NotRequested

        val posLinked = posLink.getOrElse {
            return Suppressed(request, ERROR, CriticalRestocksStage.POS_LINK, it)
        }
        if (posLinked.linked) return Suppressed(request, POS_LINKED, CriticalRestocksStage.POS_LINK)

        val scored = dueScoreGate.getOrElse {
            return Suppressed(request, SCORE_UNAVAILABLE, CriticalRestocksStage.DUE_SCORES, it)
        }
        if (scored is CriticalRestocksDueScoreGateResult.Suppressed) {
            return Suppressed(request, scored.reason, dueScoreExitStage(scored.reason))
        }

        val purchased = purchaseGate.getOrElse {
            return Suppressed(request, ERROR, CriticalRestocksStage.PURCHASES, it)
        }
        if (purchased is CriticalRestocksPurchaseGateResult.Suppressed) {
            return Suppressed(request, purchased.reason, CriticalRestocksStage.PURCHASES)
        }
        if (purchased !is CriticalRestocksPurchaseGateResult.Passed || scored !is CriticalRestocksDueScoreGateResult.Passed) {
            return NotRequested
        }

        val orderabilityFailure = firstFailure(forSaleProducts, delistedProducts)
        if (orderabilityFailure != null) {
            return Suppressed(request, ERROR, CriticalRestocksStage.ORDERABILITY, orderabilityFailure)
        }

        val forSaleTokens = forSaleProducts.getOrThrow().productTokens
        val delistedTokens = delistedProducts.getOrThrow().productTokens
        val productTokensInCart = cartProducts.getOrNull()?.productTokens.orEmpty()
        val thresholds = purchased.thresholds
        val candidates = purchased.candidates.filter {
            it.productToken in forSaleTokens && it.productToken !in delistedTokens && it.productToken !in productTokensInCart
        }
        if (!request.uncapped && !thresholds.meetsRenderGate(candidates.size)) {
            return Suppressed(request, BELOW_GATE, CriticalRestocksStage.ORDERABILITY)
        }
        if (!request.uncapped && !thresholds.meetsMinBrands(candidates.distinctBy { it.brandToken }.size)) {
            return Suppressed(request, BELOW_MIN_BRANDS, CriticalRestocksStage.ORDERABILITY)
        }

        return Eligible(
            request = request,
            thresholds = thresholds,
            dueScoresComputedAt = scored.computedAt,
            candidates = candidates,
        )
    }

    private fun firstFailure(first: Result<*>, second: Result<*>): Throwable? {
        val failures = listOfNotNull(first.exceptionOrNull(), second.exceptionOrNull())
        return failures.firstOrNull { it is RuntimeTimeoutException } ?: failures.firstOrNull()
    }

    private fun dueScoreExitStage(reason: SuppressReason): CriticalRestocksStage =
        if (reason == DISABLED) CriticalRestocksStage.DISABLED else CriticalRestocksStage.DUE_SCORES
}

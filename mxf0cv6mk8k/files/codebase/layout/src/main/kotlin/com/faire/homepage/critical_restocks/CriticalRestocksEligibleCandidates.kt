package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksStage
import com.faire.layout.CriticalRestocksThresholds
import org.joda.time.DateTime

internal sealed interface CriticalRestocksEligibleCandidates {
    data object NotRequested : CriticalRestocksEligibleCandidates

    data class Suppressed(
        val request: CriticalRestocksRequest,
        val reason: SuppressReason,
        val stage: CriticalRestocksStage,
        val failure: Throwable? = null,
    ) : CriticalRestocksEligibleCandidates

    data class Eligible(
        val request: CriticalRestocksRequest,
        val thresholds: CriticalRestocksThresholds,
        val dueScoresComputedAt: DateTime,
        val candidates: List<CriticalRestocksCandidate>,
    ) : CriticalRestocksEligibleCandidates {
        fun candidatesToScore(): List<Token<PRODUCT>> =
            candidates
                .asSequence()
                .sortedByDescending { it.dueFinal }
                .take(CriticalRestocksEarlyRetriever.lookupBound(thresholds))
                .map { it.productToken }
                .toList()
    }
}

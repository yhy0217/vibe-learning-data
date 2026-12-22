package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.layout.CriticalRestocksThresholds

internal sealed interface CriticalRestocksPurchaseGateResult {
    data object NotRequested : CriticalRestocksPurchaseGateResult

    data class Suppressed(val reason: SuppressReason) : CriticalRestocksPurchaseGateResult

    data class Passed(
        val thresholds: CriticalRestocksThresholds,
        val candidates: List<CriticalRestocksCandidate>,
    ) : CriticalRestocksPurchaseGateResult {
        val productTokens: Set<Token<PRODUCT>> = candidates.mapToSet { it.productToken }
    }
}

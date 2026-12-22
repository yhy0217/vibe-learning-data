package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.layout.CriticalRestocksThresholds
import org.joda.time.DateTime

internal sealed interface CriticalRestocksDueScoreGateResult {
    data object NotRequested : CriticalRestocksDueScoreGateResult

    data class Suppressed(val reason: SuppressReason) : CriticalRestocksDueScoreGateResult

    data class Passed(
        val request: CriticalRestocksRequest,
        val thresholds: CriticalRestocksThresholds,
        val computedAt: DateTime,
        val candidateScores: Map<Token<PRODUCT>, Double>,
        val candidateBrands: Map<Token<PRODUCT>, Token<BRAND>>,
    ) : CriticalRestocksDueScoreGateResult
}

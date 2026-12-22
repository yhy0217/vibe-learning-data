package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal sealed interface CriticalRestocksCachedDlv2Scores {
    data object NotLookedUp : CriticalRestocksCachedDlv2Scores

    data object Missing : CriticalRestocksCachedDlv2Scores

    data class Found(val scores: Map<Token<PRODUCT>, Double>) : CriticalRestocksCachedDlv2Scores
}

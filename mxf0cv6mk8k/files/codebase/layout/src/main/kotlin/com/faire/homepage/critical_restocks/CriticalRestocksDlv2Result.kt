package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal sealed interface CriticalRestocksDlv2Result {
    data object NotUsed : CriticalRestocksDlv2Result

    data object MissingRequestId : CriticalRestocksDlv2Result

    data class Scored(val scores: Map<Token<PRODUCT>, Double>) : CriticalRestocksDlv2Result

    /** Homepage scores reused from Redis for the same retailer and due-score snapshot without calling inference. */
    data class HomepageCached(val scores: Map<Token<PRODUCT>, Double>) : CriticalRestocksDlv2Result

    /** Scores the homepage request stored for the feed, read back instead of calling inference again. */
    data class Cached(val scores: Map<Token<PRODUCT>, Double>) : CriticalRestocksDlv2Result

    /** The feed has no homepage scores to reuse (DLV2 ranking off, or none stored), so its selection uses due order. */
    data object CacheMiss : CriticalRestocksDlv2Result
}

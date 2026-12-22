package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.ranking.RankerContext

/**
 * Context info for ranking products in the recs module
 *
 * @param requestId ID of the request
 * @param resultsToTake the max # of results to take
 * @param categoryPathIdentifier (optional) the category of the products
 * @param currentProductToken (optional) the current product token. i.e. current product product token on PDP
 * @param sourceName name of the source - used for logging
 * @param retrievalPurpose (optional) retrieval purpose name for metrics (e.g. "HOME_FEED", "PRODUCT_RECOMMENDATIONS")
 */
data class RecommendationConsolidatedV1ProductRankerContext(
    override val requestId: String,
    override val resultsToTake: Int,
    val categoryPathIdentifier: String? = null,
    val currentProductToken: Token<PRODUCT>? = null,
    val sourceName: String,
    val retrievalPurpose: String? = null,
) : RankerContext

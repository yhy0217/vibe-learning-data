package com.faire.layout.ranking

import com.faire.proto.data.Brand
import com.faire.ranking.RankerContext

/**
 * Context info for ranking brands in the recs module
 *
 * @param requestId ID of the request
 * @param resultsToTake the max # of results to take
 * @param currentBrand (optional) the current brand. i.e. current brand on brand page
 */
data class RecommendationConsolidatedV01BrandRankerContext(
    override val requestId: String,
    override val resultsToTake: Int,
    val currentBrand: Brand? = null,
) : RankerContext {
    companion object {
        const val SCORING_BATCH_SIZE = 50
    }
}

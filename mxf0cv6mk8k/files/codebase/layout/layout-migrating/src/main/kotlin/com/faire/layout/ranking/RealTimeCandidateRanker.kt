package com.faire.layout.ranking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Category
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.transform.CandidateSetTransformer

@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
interface RealTimeCandidateRanker<T> {
    fun rankResultsAndLogImpressions(
        sourceName: String,
        retailer: RecommenderRetailer,
        candidates: List<T>,
        candidatesToTake: Int,
        shouldLogImpressionFeatures: Boolean = false,
        requestId: String? = null,
        impressionsLogger: (List<T>) -> Unit,
        category: Category? = null,
        containerName: String? = null,
        candidateScorer: CandidateScoringModel<T>? = null,
        candidateSetTransformer: CandidateSetTransformer<T>? = null,
        minCutoffScore: Double? = null,
        minCandidatesToTake: Int? = null,
    ): List<T>
}

package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.core.http.safeExecute
import com.faire.inference.generated.callers.ProductProductVisionV21ScorerCaller
import com.faire.layout.ranking.LayoutInferenceCandidateScoringModel
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class LayoutInferenceVisionV21ScoringModel private constructor(
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val anchorProductToken: String,
) : LayoutInferenceCandidateScoringModel<RankingProduct>() {
    override fun getName(): String = VISION_V21_SCORER_NAME

    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> = finalModelFeatures

    override fun scoreCandidates(candidates: List<RankingProduct>): List<ModelCandidateScore> {
        val request = ProductProductVisionV21ScorerCaller.createRequest(
            request_id = "",
            promoted_type = "ORGANIC",
            source = null,
            identifier_type = null,
            items = candidates.map { candidate ->
                ProductProductVisionV21ScorerCaller.RequestItem(
                    product_token = candidate.token.id,
                    last_nux_product_token = anchorProductToken,
                )
            },
        )

        val response = inferencePipelineServiceClient.ProductProductVisionV21Scorer().safeExecute(
            request,
            timeout = null,
            defaultResponse = { _, _ ->
                InferencePipelineResponse()
            },
        )

        val responseItems = ProductProductVisionV21ScorerCaller.unpackResponse(response)

        return candidates.map { candidate ->
            val responseItem = responseItems.firstOrNull { it.product_token == candidate.token }
            val score = responseItem?.last_nux_product_current_product_candidate_product_vision_v2_1_cosine_similarity ?: 0.0
            ModelCandidateScore(
                CandidateScore.Score.Known(score),
                getName(),
            )
        }
    }

    companion object {
        private val finalModelFeatures = ProductProductVisionV21ScorerCaller.finalModelFeatures
        const val VISION_V21_SCORER_NAME = "product_product_vision_v2_1_scorer"
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    ) {
        fun create(context: MoreFromBrandRankingContext): LayoutInferenceVisionV21ScoringModel? {
            val anchorProductToken = context.getFeaturesContext().currentProduct.token.id
            return LayoutInferenceVisionV21ScoringModel(
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                anchorProductToken = anchorProductToken,
            )
        }
    }
}

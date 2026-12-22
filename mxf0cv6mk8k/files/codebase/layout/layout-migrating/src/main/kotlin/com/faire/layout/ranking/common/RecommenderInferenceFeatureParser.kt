package com.faire.layout.ranking.common

import com.faire.common.Token
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.inference.pipeline.types.Features

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)

object RecommenderInferenceFeatureParser {
    fun <T : Token<*>> associateCandidateTokensWithScore(
        candidateTokens: List<T>,
        featuresByTokens: Map<String, Features>,
        requestId: String,
        env: Env,
    ): Map<T, Map<String, Double>> {
        val result = candidateTokens.associateWith { token ->
            val features = featuresByTokens[token.id]
            val calibratedScore = features?.features["calibrated_score"]?.doubleValue
            val predictionScore = features?.features?.get("prediction_score")?.doubleValue
            listOfNotNull(
                calibratedScore?.let { Pair("calibrated_score", it) },
                predictionScore?.let { Pair("prediction_score", it) },
            ).toMap()
        }

        if (env.isProduction) {
            val unscoredCount = result.values.count { it.isEmpty() }
            if (unscoredCount == candidateTokens.size) {
                logger.error("No scores returned for any of $unscoredCount tokens in request $requestId")
            } else if (unscoredCount > 0) {
                logger.warn("$unscoredCount/${candidateTokens.size} tokens had no score in request $requestId")
            }
        }

        return result
    }
}

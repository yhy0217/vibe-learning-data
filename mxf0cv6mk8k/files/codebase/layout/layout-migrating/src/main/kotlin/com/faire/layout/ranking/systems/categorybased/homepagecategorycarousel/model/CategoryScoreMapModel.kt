package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model

import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore

/**
 * This is the same as com.faire.search.ranking.model.ScoreMapModel
 * except that KEY_TYPE is directly specified instead of Token<TOKEN_CLASS>,
 * This is suitable for Category, for which pathIdentifier (e.g., "food_drink|coffee_tea|teabags")
 * is broadly used instead of Token<CATEGORY> (e.g. "ctn_xxxxxxx").
 */
class CategoryScoreMapModel<CANDIDATE, KEY_TYPE>(
    private val candidateToToken: (CANDIDATE) -> KEY_TYPE,
    private val candidateScores: Map<KEY_TYPE, Double>,
    private val defaultScore: Double,
    private val modelName: String,
) : CandidateScoringModel<CANDIDATE> {
    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> {
        // No features are required - all scores are passed in via [candidateScores].
        return setOf()
    }

    override fun scoreCandidate(candidate: CANDIDATE): ModelCandidateScore {
        // TODO (Travis) - This default should probably be using Unknown
        val score = candidateScores[candidateToToken(candidate)] ?: defaultScore
        return ModelCandidateScore(CandidateScore.Score.Known(score), getName())
    }

    override fun getName(): String {
        return modelName
    }

    companion object {
        /**
         * Makes a model which just preserves whatever order we have in candidateOrder, and puts any other candidates after
         * these. This involves just making a ScoreMapModel where the scores are (max {candidateOrder} - candidateOrder)
         * since we sort into descending order of score, which needs to equal ascending order under the candidateOrder.
         */
        fun <CANDIDATE, KEY_TYPE> orderPreservingModel(
            candidateToToken: (CANDIDATE) -> KEY_TYPE,
            candidateOrder: Map<CANDIDATE, Int>,
            modelName: String = "orderPreservingModel",
        ): CategoryScoreMapModel<CANDIDATE, KEY_TYPE> {
            val maxCandidateIndex = candidateOrder.values.maxOrNull() ?: 0
            return CategoryScoreMapModel(
                candidateToToken,
                candidateOrder.entries.associate {
                    candidateToToken(it.key) to (maxCandidateIndex - it.value).toDouble()
                },
                -100.0,
                modelName,
            )
        }
    }
}

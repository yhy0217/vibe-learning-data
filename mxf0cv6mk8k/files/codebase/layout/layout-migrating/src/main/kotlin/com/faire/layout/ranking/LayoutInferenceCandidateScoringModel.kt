package com.faire.layout.ranking

import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore

abstract class LayoutInferenceCandidateScoringModel<CANDIDATE> : CandidateScoringModel<CANDIDATE> {

    final override fun scoreCandidate(
        candidate: CANDIDATE,
    ): ModelCandidateScore {
        throw IllegalStateException("Can't rank single candidates with the Inference service, use batchScoreCandidates")
    }

    final override fun batchScoreCandidates(
        candidates: List<CANDIDATE>,
    ): List<ModelCandidateScore> {
        if (candidates.isEmpty()) {
            return listOf()
        }

        return scoreCandidates(candidates)
    }

    protected abstract fun scoreCandidates(candidates: List<CANDIDATE>): List<ModelCandidateScore>

    override fun scoringBatchSize(): Int = 100
}

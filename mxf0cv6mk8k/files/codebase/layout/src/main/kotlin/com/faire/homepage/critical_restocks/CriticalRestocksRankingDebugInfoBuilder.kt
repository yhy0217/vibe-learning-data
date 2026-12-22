package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo

private const val DUE_FINAL_STEP = "dueFinal"
private const val DLV2_STEP = "dlv2"
private const val BRAND_CAP_STEP = "brandCap"
private const val RENDERED_STEP = "rendered"

/**
 * Builds the per-product ranking steps shown by the product tile debug overlay. Like search's ranking debug info, a
 * step is kept only when it changes the product's position or score.
 */
internal object CriticalRestocksRankingDebugInfoBuilder {
    fun build(
        candidates: List<CriticalRestocksCandidate>,
        dlv2Scores: Map<Token<PRODUCT>, Double>,
        ranked: List<CriticalRestocksCandidate>,
    ): Map<Token<PRODUCT>, RankingCandidateDebugInfo> {
        val dueFinalPositions = positions(candidates.sortedWith(CriticalRestocksRanker.order(mapOf())))
        val dlv2Positions = if (candidates.any { it.productToken in dlv2Scores }) {
            positions(candidates.sortedWith(CriticalRestocksRanker.order(dlv2Scores)))
        } else {
            mapOf()
        }
        val brandCapPositions = positions(ranked)

        return ranked.associate { candidate ->
            val token = candidate.productToken
            val dueFinal = RankingCandidateDebugInfo(
                steps = listOf(
                    RankingCandidateDebugStepInfo(
                        name = DUE_FINAL_STEP,
                        positionAfterStep = dueFinalPositions.getValue(token),
                        scoreAfterStep = candidate.dueFinal,
                    ),
                ),
            )
            val dlv2 = dlv2Positions[token]?.let { position ->
                withStep(dueFinal, DLV2_STEP, position, dlv2Scores[token])
            } ?: dueFinal
            token to withStep(dlv2, BRAND_CAP_STEP, brandCapPositions.getValue(token))
        }
    }

    fun withRenderedPosition(debugInfo: RankingCandidateDebugInfo, position: Int): RankingCandidateDebugInfo =
        withStep(debugInfo, RENDERED_STEP, position)

    private fun withStep(
        debugInfo: RankingCandidateDebugInfo,
        name: String,
        position: Int,
        score: Double? = null,
    ): RankingCandidateDebugInfo {
        val previous = debugInfo.steps.last()
        val scoreAfterStep = score ?: previous.scoreAfterStep
        if (previous.positionAfterStep == position && previous.scoreAfterStep == scoreAfterStep) return debugInfo
        val step = RankingCandidateDebugStepInfo(
            name = name,
            positionAfterStep = position,
            scoreAfterStep = scoreAfterStep,
        )
        return debugInfo.copy(steps = debugInfo.steps + step)
    }

    private fun positions(ordered: List<CriticalRestocksCandidate>): Map<Token<PRODUCT>, Int> =
        ordered.withIndex().associate { (position, candidate) -> candidate.productToken to position }
}

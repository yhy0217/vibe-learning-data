package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksRankingDebugInfoBuilderTest {
    private val brandA = Token.generate<BRAND>()
    private val brandB = Token.generate<BRAND>()
    private val thresholds = THRESHOLDS.copy(perBrandCap = 1, firstNWindow = 2)

    @Test
    fun `each product records its due_final, dlv2 and brand cap positions`() {
        val a0 = candidate(brandA, dueFinal = 0.5)
        val a1 = candidate(brandA, dueFinal = 0.4)
        val a2 = candidate(brandA, dueFinal = 0.3)
        val b0 = candidate(brandB, dueFinal = 0.2)
        val candidates = listOf(a0, a1, a2, b0)
        val scores = mapOf(a2.productToken to 0.9, a0.productToken to 0.8, a1.productToken to 0.7)

        val debugInfo = build(candidates, scores)

        assertThat(debugInfo.getValue(a2.productToken).steps)
            .containsExactly(step("dueFinal", 2, 0.3), step("dlv2", 0, 0.9))
        assertThat(debugInfo.getValue(a0.productToken).steps)
            .containsExactly(step("dueFinal", 0, 0.5), step("dlv2", 1, 0.8), step("brandCap", 2, 0.8))
        assertThat(debugInfo.getValue(a1.productToken).steps)
            .containsExactly(step("dueFinal", 1, 0.4), step("dlv2", 2, 0.7), step("brandCap", 3, 0.7))
    }

    @Test
    fun `an unscored product keeps its due_final score and skips steps that do not move it`() {
        val scored = candidate(brandA, dueFinal = 0.1)
        val unscored = candidate(brandB, dueFinal = 0.3)

        val debugInfo = build(listOf(scored, unscored), mapOf(scored.productToken to 0.9))

        assertThat(debugInfo.getValue(unscored.productToken).steps)
            .containsExactly(step("dueFinal", 0, 0.3), step("dlv2", 1, 0.3))
    }

    @Test
    fun `without dlv2 scores only the due_final and brand cap steps are recorded`() {
        val a0 = candidate(brandA, dueFinal = 0.5)
        val a1 = candidate(brandA, dueFinal = 0.4)
        val b0 = candidate(brandB, dueFinal = 0.2)

        val debugInfo = build(listOf(a0, a1, b0), mapOf())

        assertThat(debugInfo.getValue(a0.productToken).steps).containsExactly(step("dueFinal", 0, 0.5))
        assertThat(debugInfo.getValue(a1.productToken).steps)
            .containsExactly(step("dueFinal", 1, 0.4), step("brandCap", 2, 0.4))
        assertThat(debugInfo.getValue(b0.productToken).steps)
            .containsExactly(step("dueFinal", 2, 0.2), step("brandCap", 1, 0.2))
    }

    @Test
    fun `scores for products outside the candidates do not add a dlv2 step`() {
        val a0 = candidate(brandA, dueFinal = 0.5)

        val debugInfo = build(listOf(a0), mapOf(Token.generate<PRODUCT>() to 0.9))

        assertThat(debugInfo.getValue(a0.productToken).steps).containsExactly(step("dueFinal", 0, 0.5))
    }

    @Test
    fun `the rendered position is added only when it differs from the last step`() {
        val debugInfo = RankingCandidateDebugInfo(steps = listOf(step("dlv2", 3, 0.7)))

        assertThat(CriticalRestocksRankingDebugInfoBuilder.withRenderedPosition(debugInfo, position = 3))
            .isEqualTo(debugInfo)
        assertThat(CriticalRestocksRankingDebugInfoBuilder.withRenderedPosition(debugInfo, position = 2).steps)
            .containsExactly(step("dlv2", 3, 0.7), step("rendered", 2, 0.7))
    }

    private fun build(
        candidates: List<CriticalRestocksCandidate>,
        scores: Map<Token<PRODUCT>, Double>,
    ): Map<Token<PRODUCT>, RankingCandidateDebugInfo> = CriticalRestocksRankingDebugInfoBuilder.build(
        candidates = candidates,
        dlv2Scores = scores,
        ranked = CriticalRestocksRanker.rank(candidates, scores, thresholds),
    )

    private fun step(name: String, position: Int, score: Double): RankingCandidateDebugStepInfo =
        RankingCandidateDebugStepInfo(name = name, positionAfterStep = position, scoreAfterStep = score)

    private fun candidate(brandToken: Token<BRAND>, dueFinal: Double): CriticalRestocksCandidate =
        CriticalRestocksCandidate(
            productToken = Token.generate(),
            brandToken = brandToken,
            dueFinal = dueFinal,
            lastOrderedAt = NOW.minusDays(10),
        )
}

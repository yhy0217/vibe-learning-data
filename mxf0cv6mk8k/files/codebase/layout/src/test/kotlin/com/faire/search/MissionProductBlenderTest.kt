package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CalibratedRankingScore
import com.faire.proto.data.CalibratedRankingScores
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.search.producers.MissionSearchResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class MissionProductBlenderTest {

    @Test
    fun `orders products by calibrated score when calibrated scores are used`() {
        val result = MissionProductBlender.blend(
            missionResults = listOf(
                missionResult("a" to 0.1, "b" to 0.9, "c" to 0.5),
                missionResult("d" to 0.3, "e" to 0.7),
            ),
            useCalibratedScores = true,
        )

        assertThat(result.map { it.first.token }).containsExactly("b", "e", "c", "d", "a")
    }

    @Test
    fun `round-robins products when calibrated scores are disabled or missing`() {
        val scored = listOf(missionResult("a" to 0.1, "b" to 0.9), missionResult("c" to 0.3, "d" to 0.7))
        val partiallyScored = listOf(missionResult("a" to 0.1, "b" to 0.9), missionResult("c" to null, "d" to null))

        assertThat(MissionProductBlender.blend(scored, useCalibratedScores = false).map { it.first.token })
            .containsExactly("a", "c", "b", "d")
        assertThat(MissionProductBlender.blend(partiallyScored, useCalibratedScores = true).map { it.first.token })
            .containsExactly("a", "c", "b", "d")
    }

    @Test
    fun `dedupes products across mission results by token`() {
        val first = missionResult("a" to 0.2, "b" to 0.5)
        val second = missionResult("a" to 0.9, "c" to 0.4)

        val result = MissionProductBlender.blend(
            missionResults = listOf(first, second),
            useCalibratedScores = true,
        )

        assertThat(result.map { it.first.token to it.second }).containsExactly(
            "a" to first.response,
            "b" to first.response,
            "c" to second.response,
        )
    }

    @Test
    fun `empty input returns empty result`() {
        assertThat(MissionProductBlender.blend(missionResults = listOf(), useCalibratedScores = true)).isEmpty()
    }

    private fun missionResult(vararg tokenScores: Pair<String, Double?>): MissionSearchResult = MissionSearchResult(
        query = "query",
        missionToken = "mission",
        missionSummary = "summary",
        basisQueries = listOf(),
        requestId = "request",
        response = SearchProductsRpcSduiResponse(
            gridProducts = tokenScores.map { RpcProduct(token = it.first) },
            calibratedRankingScores = CalibratedRankingScores(
                scores = tokenScores.mapNotNull { (token, score) ->
                    score?.let { CalibratedRankingScore(productToken = token, calibratedScore = it) }
                },
            ),
        ),
    )
}

package com.faire.search

import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.search.producers.MissionSearchResult

internal object MissionProductBlender {
    /**
     * Blends mission sub-search products into one token-deduped list, each paired with its source response.
     * Orders by calibrated score if [useCalibratedScores] and every sub-search has scores, else round-robin.
     */
    fun blend(
        missionResults: List<MissionSearchResult>,
        useCalibratedScores: Boolean,
    ): List<Pair<RpcProduct, SearchProductsRpcSduiResponse>> {
        val productLists = missionResults.map { missionResult ->
            missionResult.response.gridProducts.map { it to missionResult.response }
        }
        if (!useCalibratedScores) {
            return RoundRobinMerge.merge(
                lists = productLists,
                keySelector = { it.first.token },
            )
        }
        return CalibratedScoreMerge.merge(
            lists = productLists,
            keySelector = { it.first.token },
            scoresByList = missionResults.map { result ->
                buildMap<String?, Double> {
                    result.response.calibratedRankingScores?.scores?.forEach { score ->
                        val token = score.productToken
                        val value = score.calibratedScore
                        if (token != null && value != null) put(token, value)
                    }
                }
            },
        )
    }
}

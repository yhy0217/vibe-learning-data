package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.CriticalRestocksThresholds
import com.faire.recommendations.data_providers.CrEarlyProduct

private const val CANDIDATE_LOOKUP_CAP_MULTIPLIER = 10

private val CANDIDATE_ORDER = compareByDescending<Map.Entry<Token<PRODUCT>, CrEarlyProduct>> { it.value.dueFinal }
    .thenBy { it.key.id }

internal object CriticalRestocksEarlyRetriever {
    fun lookupBound(thresholds: CriticalRestocksThresholds): Int = thresholds.cap * CANDIDATE_LOOKUP_CAP_MULTIPLIER

    fun retrieve(
        products: Map<Token<PRODUCT>, CrEarlyProduct>,
        thresholds: CriticalRestocksThresholds,
        maxCandidates: Int = Int.MAX_VALUE,
    ): Map<Token<PRODUCT>, CrEarlyProduct> {
        val brandMaxDueFinal = products.values
            .groupBy { it.brandToken }
            .mapValues { (_, products) -> products.maxOf { it.dueFinal } }
        return products
            .filterValues { brandMaxDueFinal.getValue(it.brandToken) >= thresholds.brandDueFloor }
            .entries
            .sortedWith(CANDIDATE_ORDER)
            .take(maxCandidates)
            .associate { (productToken, product) -> productToken to product }
    }
}

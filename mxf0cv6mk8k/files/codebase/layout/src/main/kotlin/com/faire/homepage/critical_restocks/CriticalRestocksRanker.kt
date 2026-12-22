package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.CriticalRestocksThresholds

internal object CriticalRestocksRanker {
    fun rank(
        candidates: List<CriticalRestocksCandidate>,
        dlv2Scores: Map<Token<PRODUCT>, Double>,
        thresholds: CriticalRestocksThresholds,
    ): List<CriticalRestocksCandidate> =
        limitBrandsInFirstWindow(candidates.sortedWith(order(dlv2Scores)), thresholds) { it.brandToken }

    fun order(dlv2Scores: Map<Token<PRODUCT>, Double>): Comparator<CriticalRestocksCandidate> =
        compareByDescending<CriticalRestocksCandidate> { dlv2Scores[it.productToken] ?: Double.NEGATIVE_INFINITY }
            .thenByDescending { it.dueFinal }
            .thenByDescending { it.lastOrderedAt.millis }
            .thenBy { it.productToken.id }

    fun <T> limitBrandsInFirstWindow(
        ordered: List<T>,
        thresholds: CriticalRestocksThresholds,
        brandOf: (T) -> Token<BRAND>,
    ): List<T> {
        val window = minOf(thresholds.firstNWindow, ordered.size)
        if (window <= 0) return ordered

        val tilesByBrand = mutableMapOf<Token<BRAND>, Int>()
        val firstWindow = mutableListOf<Int>()
        for ((index, candidate) in ordered.withIndex()) {
            if (firstWindow.size == window) break
            val brand = brandOf(candidate)
            val brandTiles = tilesByBrand.getOrElse(brand) { 0 }
            if (brandTiles < thresholds.perBrandCap) {
                tilesByBrand[brand] = brandTiles + 1
                firstWindow += index
            }
        }

        if (firstWindow.size < window) {
            val placed = firstWindow.toSet()
            firstWindow += ordered.indices.filterNot { it in placed }.take(window - firstWindow.size)
        }

        val placed = firstWindow.toSet()
        return firstWindow.map { ordered[it] } + ordered.filterIndexed { index, _ -> index !in placed }
    }
}

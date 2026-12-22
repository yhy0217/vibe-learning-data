package com.faire.layout.browse_landing_page.retailer_layout_recommenders

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER

/**
 * The Browse tab top grid's tiles for one retailer request, in render order, before the
 * retailer-specific Brand Updates and Faire Source insights are applied.
 * [areInsightsProducedInGraph] tells whether the insights come from their own producer graph nodes
 * or are fetched by the recommender itself.
 */
data class BrowseTabTopGridEntries(
    val retailerToken: Token<RETAILER>,
    val tiles: List<BrowseTabTopGridTileData>,
    val areInsightsProducedInGraph: Boolean,
) {
    fun producesInsightFor(tileIdentifier: String): Boolean {
        return areInsightsProducedInGraph && tiles.any { it.identifier == tileIdentifier }
    }
}

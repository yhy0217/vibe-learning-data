package com.faire.layout.see_more

import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderDataWithProductTiles

/**
 * Shared [RecommenderData] for see-more SDUI recommenders. Carries only fetch-derived fields;
 * localized titles are resolved in [SeeMoreSduiRecommender.convert].
 */
data class SeeMoreSduiData(
    override val recommenderClassName: String,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}

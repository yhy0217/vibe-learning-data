package com.faire.layout.homepage

import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderDataWithProductTiles

data class RecentlyViewedProductsSduiDataV2(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL,
    val settingsToAssignOnClientView: List<String> = listOf(),
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val showVerticalImagery: Boolean? = null
}

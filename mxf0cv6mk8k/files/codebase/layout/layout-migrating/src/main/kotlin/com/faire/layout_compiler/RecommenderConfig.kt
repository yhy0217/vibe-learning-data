package com.faire.layout_compiler

import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.scope.LegacyRenderingConfig

/**
 * @param minTileOverride: The minimum number of tiles needed for the layout element to show.
 * @param maxTileOverride: The maximum number of tiles that the layout element should show.
 * @param filterContent: Whether brand and product filtering by restrictions is enabled for this recommender.
 * @param shuffleTokens: Whether to shuffle the order of recommended items based on their tokens.
 * @param populateTokenBasedLayoutData: Whether to enrich layout data based on tokens.
 * @param recommenderClassNameOverride: Override to use a different recommender class name than the default.
 * @param badgeRenderingConfigOverride: Override the default context used when fetching badges.
 * @param productTilePolicy: The built [ProductTilePolicy] applied to the product tiles this recommender returns.
 */
data class RecommenderConfig(
    val minTileOverride: Int? = null,
    val maxTileOverride: Int? = null,
    val filterContent: Boolean = true,
    @Deprecated(
        "ShuffleTokens is deprecated and will be removed in future versions. " +
            "Please do the shuffling manually when converting to components instead.",
    )
    val shuffleTokens: Boolean = false,
    val populateTokenBasedLayoutData: Boolean = true,
    val recommenderClassNameOverride: String? = null,
    val badgeRenderingConfigOverride: LegacyRenderingConfig? = null,
    val includeSalesPausedProducts: Boolean = false,
    val productTilePolicy: ProductTilePolicy = ProductTilePolicy(),
) {
    companion object {
        val DEFAULT = RecommenderConfig()
    }
}

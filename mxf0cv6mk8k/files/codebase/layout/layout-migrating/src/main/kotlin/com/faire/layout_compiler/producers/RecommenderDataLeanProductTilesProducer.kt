package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.images.applyXpAwarePortraitCrop
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.layout_compiler.product_tiles.producers.VisibleLeanProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LeanProductTile
import com.faire.wire.response_filters.ProductBadgeContainerXPComputer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RecommenderDataLeanProductTilesProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        visibleLeanProductTiles: VisibleLeanProductTiles,
        context: LayoutCompilerContext,
    ): Map<RecommenderData, Map<String, LeanProductTile>> {
        return adjustedRecommenderData.associateWith { recommenderData ->
            if (recommenderData !is RecommenderDataWithProducts) return@associateWith mapOf()

            val badgeRenderingConfig = recommenderData.getRecommenderByContext(context)?.badgeRenderingConfig(context)
                ?: context.badgeRenderingConfig
            val scopedTiles = visibleLeanProductTiles.byScope[badgeRenderingConfig].orEmpty()
            val productTiles = getProductTilesByOverridingDFCId(
                recommenderData = recommenderData,
                context = context,
                leanProductTiles = scopedTiles,
            )
            val productTilesWithImageOrientation = setImageOrientation(productTiles, recommenderData)

            val settingNamesToPropagateByProductToken = computeTokensForAssignment(productTilesWithImageOrientation)
            productTilesWithImageOrientation.associate { tile ->
                tile.product!!.impressionId!! to filterLeanProductTile(
                    productTile = tile,
                    settingNamesToPropagateByProductToken = settingNamesToPropagateByProductToken,
                )
            }
        }
    }

    /**
     * Determines the data fetch candidate ids to be used for each [LeanProductTile] in the given [RecommenderDataWithProducts].
     * Preserves the data fetch candidate ids from the [LeanProductTile]s based on the data fetch candidate ids provided
     * in the [RecommenderDataWithProducts] 'rpcProducts' field.
     */
    private fun getProductTilesByOverridingDFCId(
        recommenderData: RecommenderDataWithProducts,
        context: LayoutCompilerContext,
        leanProductTiles: List<LeanProductTile>,
    ): List<LeanProductTile> {
        val leanProductTilesByToken = leanProductTiles.associateBy { it.product!!.token }
        val leanProductTilesByEnrichmentDataFetchCandidateId = leanProductTiles
            .filter { it.product?.impressionId != null }
            .associateBy { it.product!!.impressionId!! }

        return recommenderData.effectiveProducts(context)
            .mapNotNull { rpcProduct ->
                val dataFetchCandidateId = rpcProduct.impressionId ?: return@mapNotNull null
                val productTile = leanProductTilesByEnrichmentDataFetchCandidateId[dataFetchCandidateId]
                    ?: leanProductTilesByToken[rpcProduct.token.id]
                    ?: return@mapNotNull null
                dataFetchCandidateId to productTile.copy(
                    product = productTile.product?.copy(impressionId = dataFetchCandidateId),
                )
            }.toMap().values.toList()
    }

    /**
     * Takes the [RecommenderDataWithProducts] guidance regarding image orientation and applies it to all contained [LeanProductTile].
     * If no guidance is present, this is no-op.
     * Otherwise, this may override the image orientation already set in the contained tiles.
     *
     * @see [ProductPageLayoutElementAdjuster.adjustMiniShop]
     *
     * TODO (FD-297317) Consolidate LeanProductTile.imageOrientation logic
     */
    private fun setImageOrientation(
        productTiles: List<LeanProductTile>,
        recommenderData: RecommenderDataWithProducts,
    ): List<LeanProductTile> {
        return productTiles.map { productTile ->
            if (recommenderData.showVerticalImagery == true) {
                val portraitOrientation = LeanProductTile.ImageOrientation.PORTRAIT
                productTile.copy(
                    imageOrientation = portraitOrientation,
                    bestImage = productTile.bestImage.applyXpAwarePortraitCrop(),
                )
            } else {
                productTile
            }
        }
    }

    // For each the settings listed in the products' badgeList, find the first product token that specifies that setting
    // in its own badgeList.
    private fun computeTokensForAssignment(productTiles: List<LeanProductTile>): Map<Token<PRODUCT>, List<String>> {
        return ProductBadgeContainerXPComputer.computeTokensForAssignment(
            productTiles.mapNotNull { leanProductTile ->
                val productToken = leanProductTile.product?.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val badgeList = leanProductTile.badgeList ?: return@mapNotNull null
                productToken to badgeList
            }.toMap(),
        )
    }

    private fun filterLeanProductTile(
        productTile: LeanProductTile,
        settingNamesToPropagateByProductToken: Map<Token<PRODUCT>, List<String>>,
    ): LeanProductTile {
        val settingsToPopulate = settingNamesToPropagateByProductToken[productTile.product?.token?.toToken()]
            ?: return productTile

        return productTile.copy(
            settingsToAssignOnView = productTile.settingsToAssignOnView + settingsToPopulate,
        )
    }
}

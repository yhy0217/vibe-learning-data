package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.applyXpAwarePortraitCrop
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LeanProductTile
import com.faire.wire.response_filters.ProductBadgeContainerXPComputer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RecommenderDataProductTileDataProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        visibleProductTileData: VisibleProductTileData,
        context: LayoutCompilerContext,
    ): Map<RecommenderData, Map<String, ProductTileData>> {
        return adjustedRecommenderData.associateWith { recommenderData ->
            if (recommenderData !is RecommenderDataWithProducts) return@associateWith mapOf()

            val badgeRenderingConfig = recommenderData.getRecommenderByContext(context)?.badgeRenderingConfig(context)
                ?: context.badgeRenderingConfig
            val scopedTiles = visibleProductTileData.byRenderingConfig[badgeRenderingConfig].orEmpty()
            val productTiles = getProductTilesByOverridingDFCId(
                recommenderData = recommenderData,
                context = context,
                productTiles = scopedTiles,
            )
            val productTilesWithImageOrientation = setImageOrientation(productTiles, recommenderData)

            val settingNamesToPropagateByProductToken = computeTokensForAssignment(productTilesWithImageOrientation)
            productTilesWithImageOrientation.associate { tile ->
                tile.product!!.impressionId!! to propagateSettingsToAssignOnView(
                    productTile = tile,
                    settingNamesToPropagateByProductToken = settingNamesToPropagateByProductToken,
                )
            }
        }
    }

    private fun getProductTilesByOverridingDFCId(
        recommenderData: RecommenderDataWithProducts,
        context: LayoutCompilerContext,
        productTiles: List<ProductTileData>,
    ): List<ProductTileData> {
        val productTilesByToken = productTiles.associateBy { it.product!!.token }
        val productTilesByEnrichmentDataFetchCandidateId = productTiles
            .filter { it.product?.impressionId != null }
            .associateBy { it.product!!.impressionId!! }

        return recommenderData.effectiveProducts(context)
            .mapNotNull { rpcProduct ->
                val dataFetchCandidateId = rpcProduct.impressionId ?: return@mapNotNull null
                val productTile = productTilesByEnrichmentDataFetchCandidateId[dataFetchCandidateId]
                    ?: productTilesByToken[rpcProduct.token.id]
                    ?: return@mapNotNull null
                dataFetchCandidateId to productTile.copy(
                    product = productTile.product?.copy(impressionId = dataFetchCandidateId),
                )
            }.toMap().values.toList()
    }

    private fun setImageOrientation(
        productTiles: List<ProductTileData>,
        recommenderData: RecommenderDataWithProducts,
    ): List<ProductTileData> {
        return productTiles.map { productTile ->
            if (recommenderData.showVerticalImagery == true) {
                productTile.copy(
                    imageOrientation = LeanProductTile.ImageOrientation.PORTRAIT,
                    bestImage = productTile.bestImage.applyXpAwarePortraitCrop(),
                )
            } else {
                productTile
            }
        }
    }

    private fun computeTokensForAssignment(productTiles: List<ProductTileData>): Map<Token<PRODUCT>, List<String>> {
        return ProductBadgeContainerXPComputer.computeTokensForAssignmentFromXpSettings(
            productTiles.mapNotNull { productTile ->
                val productToken = productTile.product?.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val badgeList = productTile.badgeList ?: return@mapNotNull null
                productToken to badgeList.badgeXpSettings
            }.toMap(),
        )
    }

    private fun propagateSettingsToAssignOnView(
        productTile: ProductTileData,
        settingNamesToPropagateByProductToken: Map<Token<PRODUCT>, List<String>>,
    ): ProductTileData {
        val settingsToPopulate = settingNamesToPropagateByProductToken[productTile.product?.token?.toToken()]
            ?: return productTile

        return productTile.copy(
            settingsToAssignOnView = productTile.settingsToAssignOnView + settingsToPopulate,
        )
    }
}

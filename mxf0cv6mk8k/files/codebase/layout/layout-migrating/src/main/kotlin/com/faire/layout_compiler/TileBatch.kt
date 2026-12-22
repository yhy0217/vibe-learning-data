package com.faire.layout_compiler

import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.InsightTile
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QuickAddProductTile
import com.faire.proto.layout.LayoutBrand

class TileBatch private constructor(
    val enrichedProductTilesByImpressionId: Map<String, EnrichedProductTile>,
    private val enrichedBrandTiles: Map<Token<BRAND>, EnrichedBrandTile>,
    private val insightTiles: Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile>,
    private val flashSaleTiles: Map<Token<FLASH_SALE>, FlashSaleTile>,
    // Category and image fan use string keys (no token type)
    private val categoryTiles: Map<String, CategoryTile>,
    private val imageFanTiles: Map<String, LayoutElementImageFanTile>,
) : BatchContext {

    override fun isEmpty(): Boolean = this === EMPTY

    override fun recoverProductTiles(products: List<ProductForEnrichment>): Map<ProductForEnrichment, EnrichedProductTile> {
        return products.mapNotNull { product ->
            val impressionId = product.impressionId ?: return@mapNotNull null
            enrichedProductTilesByImpressionId[impressionId]?.let { product to it }
        }.toMap()
    }

    override fun recoverBrandTiles(keys: List<Token<BRAND>>): Map<Token<BRAND>, EnrichedBrandTile> {
        return keys.mapNotNull { token ->
            enrichedBrandTiles[token]?.let { token to it }
        }.toMap()
    }

    override fun recoverFlashSaleTiles(keys: List<Token<FLASH_SALE>>): Map<Token<FLASH_SALE>, FlashSaleTile> {
        return keys.mapNotNull { token ->
            flashSaleTiles[token]?.let { token to it }
        }.toMap()
    }

    override fun recoverInsightTiles(
        keys: List<Token<RETAILER_BRAND_INSIGHT>>,
    ): Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile> {
        return keys.mapNotNull { token ->
            insightTiles[token]?.let { token to it }
        }.toMap()
    }

    override fun recoverCategoryTiles(keys: List<String>): Map<String, CategoryTile> {
        return keys.mapNotNull { key ->
            categoryTiles[key]?.let { key to it }
        }.toMap()
    }

    override fun recoverImageFanTiles(keys: List<String>): Map<String, LayoutElementImageFanTile> {
        return keys.mapNotNull { key ->
            imageFanTiles[key]?.let { key to it }
        }.toMap()
    }

    companion object {
        val EMPTY = TileBatch(
            enrichedProductTilesByImpressionId = mapOf(),
            enrichedBrandTiles = mapOf(),
            insightTiles = mapOf(),
            flashSaleTiles = mapOf(),
            categoryTiles = mapOf(),
            imageFanTiles = mapOf(),
        )

        fun build(
            leanProductTilesByImpressionId: Map<String, LeanProductTile>,
            leanProductTileBrands: Map<String, LeanProductTile.Brand>,
            quickAddProductTilesByToken: Map<String, QuickAddProductTile>,
            brandTilesByToken: Map<Token<BRAND>, BrandTile>,
            layoutBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
            brandReviewSummaries: Map<Token<BRAND>, BrandReviewSummaryFetcher.BrandReviewSummary>,
            insightTilesByToken: Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile>,
            flashSaleTilesByToken: Map<Token<FLASH_SALE>, FlashSaleTile>,
            categoryTilesMap: Map<String, CategoryTile>,
            imageFanTilesMap: Map<String, LayoutElementImageFanTile>,
        ): TileBatch {
            return buildFromProductTileData(
                productTileDataByImpressionId = leanProductTilesByImpressionId.mapValues { (_, leanProductTile) ->
                    leanProductTile.toProductTileData()
                },
                leanProductTileBrands = leanProductTileBrands,
                quickAddProductTilesByToken = quickAddProductTilesByToken,
                brandTilesByToken = brandTilesByToken,
                layoutBrandsByToken = layoutBrandsByToken,
                brandReviewSummaries = brandReviewSummaries,
                insightTilesByToken = insightTilesByToken,
                flashSaleTilesByToken = flashSaleTilesByToken,
                categoryTilesMap = categoryTilesMap,
                imageFanTilesMap = imageFanTilesMap,
            )
        }

        fun buildFromProductTileData(
            productTileDataByImpressionId: Map<String, ProductTileData>,
            leanProductTileBrands: Map<String, LeanProductTile.Brand>,
            quickAddProductTilesByToken: Map<String, QuickAddProductTile>,
            brandTilesByToken: Map<Token<BRAND>, BrandTile>,
            layoutBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
            brandReviewSummaries: Map<Token<BRAND>, BrandReviewSummaryFetcher.BrandReviewSummary>,
            insightTilesByToken: Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile>,
            flashSaleTilesByToken: Map<Token<FLASH_SALE>, FlashSaleTile>,
            categoryTilesMap: Map<String, CategoryTile>,
            imageFanTilesMap: Map<String, LayoutElementImageFanTile>,
        ): TileBatch {
            val enrichedProductTilesByImpressionId = productTileDataByImpressionId.mapValues { (_, productTileData) ->
                val productToken = productTileData.product?.token
                val brandToken = productTileData.product?.brandToken
                EnrichedProductTile(
                    productTile = productTileData,
                    brand = brandToken?.let { leanProductTileBrands[it] },
                    quickAddProductTile = productToken?.let { quickAddProductTilesByToken[it] },
                )
            }

            val enrichedBrandTiles = brandTilesByToken.mapValues { (token, brandTile) ->
                EnrichedBrandTile(
                    brandTile = brandTile,
                    layoutBrand = layoutBrandsByToken[token],
                    reviewSummary = brandReviewSummaries[token],
                )
            }

            return TileBatch(
                enrichedProductTilesByImpressionId = enrichedProductTilesByImpressionId,
                enrichedBrandTiles = enrichedBrandTiles,
                insightTiles = insightTilesByToken,
                flashSaleTiles = flashSaleTilesByToken,
                categoryTiles = categoryTilesMap,
                imageFanTiles = imageFanTilesMap,
            )
        }
    }
}

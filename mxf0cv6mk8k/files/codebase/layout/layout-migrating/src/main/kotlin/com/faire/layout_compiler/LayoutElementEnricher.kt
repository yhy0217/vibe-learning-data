package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandTileFactory
import com.faire.layout.OnClickEventNames.MINI_BRAND_COLLECTION
import com.faire.layout.OnClickEventNames.MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER
import com.faire.layout.OnClickEventNames.MINI_BRAND_SIMILAR_PRODUCTS
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.OnClickEventNames.PDP_SIMILAR_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.fromLayoutBrand
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.withRootImpressionId
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.InsightTile
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.LARGE_PRODUCT_GRID
import com.faire.proto.data.LayoutElement.Type.LEAN_PRODUCT_WITH_BRAND_TILE_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_GRID
import com.faire.proto.data.LayoutElement.Type.SAMPLE_REQUEST_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.VERTICALLY_EXPANDABLE_PRODUCT_GRID
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.LeanProductWithBrandTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val MINI_BRAND_SHOP_EVENT_NAMES = setOf(
    PDP_MORE_FROM_MAKER,
    MINI_BRAND_COLLECTION,
    MINI_BRAND_SIMILAR_PRODUCTS,
    MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER,
)

@Singleton
class LayoutElementEnricher @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val brandTileFactory: BrandTileFactory,
    private val impressionsRecorder: ImpressionsRecorder,
) {
    fun enrich(
        context: LayoutCompilerContext,
        data: LayoutElementRecommenderDataInterface,
        batch: BatchContext,
    ): LayoutElementRecommenderDataInterface {
        val element = data.layoutElement
        val enrichedElement = when (data) {
            is RecommenderDataWithProductTiles -> {
                val products = context.getEffectiveRecoveryKeys(data)
                enrichProductElement(
                    element = element,
                    products = products,
                    tiles = batch.recoverProductTiles(products),
                    parentImpressionId = context.parentImpressionId,
                )
            }
            is RecommenderDataWithBrandTiles -> {
                enrichBrandElement(context, element, data, batch)
            }
            is RecommenderDataWithInsightTiles -> {
                // Each element only receives tiles matching its own recoveryKeys.
                val tiles = data.recoverInsightTiles(batch)
                enrichInsightElement(element, tiles)
            }
            is RecommenderDataWithFlashSaleTiles -> {
                val tiles = data.recoverFlashSaleTiles(batch)
                enrichFlashSaleElement(element, tiles)
            }
            is RecommenderDataWithCategoryTiles -> {
                val tiles = data.recoverCategoryTiles(batch)
                enrichCategoryElement(element, tiles)
            }
            is RecommenderDataWithImageFanTiles -> {
                val tiles = data.recoverImageFanTiles(batch)
                enrichImageFanElement(element, tiles)
            }
            else -> element
        }
        return data.copy(layoutElement = enrichedElement)
    }

    private fun enrichProductElement(
        element: LayoutElement,
        products: List<ProductForEnrichment>,
        tiles: Map<ProductForEnrichment, EnrichedProductTile>,
        parentImpressionId: String?,
    ): LayoutElement {
        return when {
            element.type in LEAN_PRODUCT_TILE_LAYOUT_ELEMENT_TYPES ||
                element.onClickEventName in MINI_BRAND_SHOP_EVENT_NAMES -> {
                element.copy(
                    layoutElementData = products.mapNotNull { product ->
                        val enriched = tiles[product] ?: return@mapNotNull null
                        LayoutElementData(leanProductTile = enriched.productTile.toLeanProductTile())
                    },
                )
            }
            element.type == BUY_FROM_SAMPLES_CAROUSEL -> {
                element.copy(
                    layoutElementData = products.mapNotNull { product ->
                        val enriched = tiles[product] ?: return@mapNotNull null
                        val quickAddProductTile = enriched.quickAddProductTile ?: return@mapNotNull null

                        LayoutElementData(
                            quickAddProductTile = quickAddProductTile.copy(
                                expectedShippingDate = enriched.productTile.expectedShippingDate,
                                product = quickAddProductTile.product!!.copy(
                                    isHighlightedProductForPromotionalEvent = enriched.productTile
                                        .isHighlightedProductForPromotionalEvent,
                                ),
                            ),
                        )
                    },
                )
            }
            element.type in LEAN_PRODUCT_WITH_BRAND_TILE_LAYOUT_ELEMENT_TYPES -> {
                // Only the Similar Products carousel backfills rootImpressionId, matching the SDUI path
                // (ProductPageSimilarProductsSduiProducerRecommender).
                val rootImpressionId = parentImpressionId
                    .takeIf { element.onClickEventName?.endsWith(PDP_SIMILAR_PRODUCTS) == true }
                element.copy(
                    layoutElementData = products.mapNotNull { product ->
                        val enriched = tiles[product] ?: return@mapNotNull null

                        LayoutElementData(
                            leanProductWithBrandTile = LeanProductWithBrandTile(
                                product = enriched.productTile.withRootImpressionId(rootImpressionId).toLeanProductTile(),
                                brand = enriched.brand!!,
                            ),
                        )
                    },
                )
            }
            else -> element
        }
    }

    private fun enrichBrandElement(
        context: LayoutCompilerContext,
        element: LayoutElement,
        data: RecommenderDataWithBrandTiles,
        batch: BatchContext,
    ): LayoutElement {
        val tiles = data.recoverBrandTiles(batch)
        val effectiveRecoveryKeys = data.effectiveBrandTokens(context)

        val rawBrandTiles = if (element.type == SAMPLE_REQUEST_CAROUSEL) {
            val brands = effectiveRecoveryKeys.mapNotNull { token -> tiles[token]?.layoutBrand }
            val impressionIdsByToken = effectiveRecoveryKeys.mapNotNull { token ->
                tiles[token]?.brandTile?.impressionId?.let { token to it }
            }.toMap()
            val ctaText = stringTranslator.get("layout.sample_brands_homepage_carousel.tile_cta_text")
            brandTileFactory.createBrandTiles(
                brands = brands.map { BrandTileFactory.BrandTileBrand.fromLayoutBrand(it) },
                impressionIdsByToken = impressionIdsByToken,
                brandPromoString = ctaText,
                useSquaredImageForProfile = true,
                useFormattedBasedIn = true,
            ).mapNotNull { it.brandTile }
        } else {
            effectiveRecoveryKeys.mapNotNull { token -> tiles[token]?.brandTile }
        }

        val brandTilesWithImpressionId = impressionsRecorder.populateImpressionIdsForBrandTiles(rawBrandTiles)
        return element.copy(
            layoutElementData = brandTilesWithImpressionId.map { brandTile ->
                LayoutElementData(brandTile = brandTile)
            },
        )
    }

    private fun enrichInsightElement(
        element: LayoutElement,
        tiles: Map<Token<TokenType.RETAILER_BRAND_INSIGHT>, InsightTile>,
    ): LayoutElement {
        return element.copy(
            layoutElementData = tiles.values.map {
                LayoutElementData(insightTile = it)
            },
        )
    }

    private fun enrichFlashSaleElement(
        element: LayoutElement,
        tiles: Map<Token<TokenType.FLASH_SALE>, FlashSaleTile>,
    ): LayoutElement {
        return element.copy(
            layoutElementData = element.tokens.mapNotNull { tokenString ->
                val tile = tiles.entries.firstOrNull { it.key.id == tokenString }?.value ?: return@mapNotNull null
                LayoutElementData(flashSaleTile = tile)
            },
        )
    }

    private fun enrichCategoryElement(
        element: LayoutElement,
        tiles: Map<String, CategoryTile>,
    ): LayoutElement {
        return element.copy(
            layoutElementData = element.layoutElementData + element.tokens
                .mapNotNull { tiles[it] }
                .map { LayoutElementData(categoryTile = it) },
        )
    }

    private fun enrichImageFanElement(
        element: LayoutElement,
        tiles: Map<String, LayoutElementImageFanTile>,
    ): LayoutElement {
        return element.copy(
            layoutElementData = element.tokens
                .mapNotNull { tiles[it] }
                .map { LayoutElementData(imageFanTile = it) },
        )
    }

    companion object {
        /** Shared with [LegacyLayoutElementBuilder], whose tile mapping mirrors [enrichProductElement]. */
        internal val LEAN_PRODUCT_TILE_LAYOUT_ELEMENT_TYPES = setOf(
            HIGHLIGHTED_PRODUCTS_CAROUSEL,
            LARGE_PRODUCT_GRID,
        )

        /** Shared with [LegacyLayoutElementBuilder], whose tile mapping mirrors [enrichProductElement]. */
        internal val LEAN_PRODUCT_WITH_BRAND_TILE_LAYOUT_ELEMENT_TYPES = setOf(
            PRODUCT_TILE_CAROUSEL,
            LEAN_PRODUCT_WITH_BRAND_TILE_CAROUSEL,
            PRODUCT_TILE_GRID,
            VERTICALLY_EXPANDABLE_PRODUCT_GRID,
            PRODUCT_PAGE_HEADER_CAROUSEL,
        )
    }
}

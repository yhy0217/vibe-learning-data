package com.faire.layout_compiler

import com.faire.events.ImpressionsRecorder
import com.faire.layout.OnClickEventNames.MINI_BRAND_COLLECTION
import com.faire.layout.OnClickEventNames.MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER
import com.faire.layout.OnClickEventNames.MINI_BRAND_SIMILAR_PRODUCTS
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.withRootImpressionId
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LeanProductWithBrandTile

/**
 * Builds the [LayoutElement] a migrated [ComponentProducerRecommender] serves on the legacy
 * `LayoutElement`-only endpoints, from the same updated data and [TileBatch] its `convert()` uses
 * for the native SDUI path. Call from the `convertToLegacyLayoutElementComponents` branch and wrap
 * the result with `GenericServerDrivenLayoutConverter.createLayoutElementConversionInput(...).toLegacyComponent()`.
 *
 * Tile enrichment mirrors [LayoutElementEnricher.enrichProductElement]'s per-type mapping (sharing
 * its element-type family sets): lean product tiles for the `LEAN_PRODUCT_TILE` family, quick-add
 * tiles for `BUY_FROM_SAMPLES_CAROUSEL`, and lean-product-with-brand tiles for the
 * `LEAN_PRODUCT_WITH_BRAND_TILE` family, which is what the legacy `LayoutElementRecommender`s
 * produce on those endpoints. Types outside those families (e.g. `NO_OP_LAYOUT_ELEMENT`) — and any
 * element whose batch has no tiles — keep their tokens with empty `layoutElementData`, matching the
 * legacy unenriched behavior. `findSimilarRootImpressionId` mirrors
 * [LayoutElementEnricher.enrichProductElement]'s backfill, which only runs for legacy-authored elements.
 */
private val MINI_BRAND_SHOP_EVENT_NAMES = setOf(
    PDP_MORE_FROM_MAKER,
    MINI_BRAND_COLLECTION,
    MINI_BRAND_SIMILAR_PRODUCTS,
    MINI_BRAND_FREQUENTLY_BOUGHT_TOGETHER,
)

object LegacyLayoutElementBuilder {
    fun buildProductCarouselElement(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: TileBatch,
        mainText: String?,
        placement: LayoutElement.Placement?,
        type: LayoutElement.Type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
        loggingData: ComponentLoggingData? = null,
        descriptionText: String? = null,
        categoryPageIdentifier: String? = null,
        platform: LayoutElement.Platform? = null,
        priority: Long? = null,
        retailerIdentifier: String? = null,
        ctaText: String? = null,
        ctaLink: String? = null,
        onClickEventName: String? = null,
        showVerticalImagery: Boolean? = null,
        layoutElementDataAssignSettingsOnClientView: List<String> = listOf(),
        findSimilarRootImpressionId: String? = null,
    ): LayoutElement {
        val effectiveKeys = data.effectiveProducts(context).map { it.toProto() }
        val tiles = data.recoverOrderedProductTiles(context, batch)
        val effectiveOnClickEventName = onClickEventName ?: data.onClickEventName
        return LayoutElement(
            type = type,
            placement = placement,
            displayPage = context.displayPage,
            recommenderClassName = data.recommenderClassName,
            mainText = mainText,
            descriptionText = descriptionText,
            onClickEventName = effectiveOnClickEventName,
            loggingData = loggingData,
            categoryPageIdentifier = categoryPageIdentifier,
            platform = platform,
            priority = priority,
            retailerIdentifier = retailerIdentifier,
            ctaText = ctaText,
            ctaLink = ctaLink,
            showVerticalImagery = showVerticalImagery,
            layoutElementDataAssignSettingsOnClientView = layoutElementDataAssignSettingsOnClientView,
            // The legacy pipeline's copyWithRecoveryKey stamps rpcProducts alongside tokens on every
            // product element, so the legacy endpoints expose both.
            tokens = effectiveKeys.mapNotNull { it.token },
            rpcProducts = effectiveKeys,
            layoutElementData = tiles.mapNotNull { enriched ->
                toLayoutElementData(
                    type = type,
                    enriched = enriched,
                    onClickEventName = effectiveOnClickEventName,
                    findSimilarRootImpressionId = findSimilarRootImpressionId,
                )
            },
        )
    }

    private fun toLayoutElementData(
        type: LayoutElement.Type,
        enriched: EnrichedProductTile,
        onClickEventName: String?,
        findSimilarRootImpressionId: String?,
    ): LayoutElementData? {
        val leanProductTile = enriched.productTile.withRootImpressionId(findSimilarRootImpressionId).toLeanProductTile()
        return when {
            type in LayoutElementEnricher.LEAN_PRODUCT_TILE_LAYOUT_ELEMENT_TYPES ||
                onClickEventName in MINI_BRAND_SHOP_EVENT_NAMES -> {
                LayoutElementData(leanProductTile = leanProductTile)
            }
            type == BUY_FROM_SAMPLES_CAROUSEL -> {
                val quickAddProductTile = enriched.quickAddProductTile ?: return null
                LayoutElementData(
                    quickAddProductTile = quickAddProductTile.copy(
                        expectedShippingDate = enriched.productTile.expectedShippingDate,
                        product = quickAddProductTile.product!!.copy(
                            isHighlightedProductForPromotionalEvent = enriched.productTile
                                .isHighlightedProductForPromotionalEvent,
                        ),
                    ),
                )
            }
            type in LayoutElementEnricher.LEAN_PRODUCT_WITH_BRAND_TILE_LAYOUT_ELEMENT_TYPES -> {
                LayoutElementData(
                    leanProductWithBrandTile = LeanProductWithBrandTile(
                        product = leanProductTile,
                        brand = enriched.brand!!,
                    ),
                )
            }
            else -> null
        }
    }

    /**
     * Brand-tile analog of [buildProductCarouselElement]. Tile enrichment mirrors
     * [LayoutElementEnricher.enrichBrandElement]'s non-`SAMPLE_REQUEST_CAROUSEL` branch: recover the
     * brand tiles from [batch] in recovery-key order and stamp impression ids the same way, so the
     * `LayoutElementData` served here matches what the legacy `LayoutElementRecommender`s produce.
     */
    fun buildBrandCarouselElement(
        context: LayoutCompilerContext,
        data: RecommenderDataWithBrandTiles,
        batch: TileBatch,
        impressionsRecorder: ImpressionsRecorder,
        mainText: String?,
        placement: LayoutElement.Placement,
        type: LayoutElement.Type = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL,
        mainTextColor: String? = null,
        loggingData: ComponentLoggingData? = null,
        categoryPageIdentifier: String? = null,
        platform: LayoutElement.Platform? = null,
        retailerIdentifier: String? = null,
    ): LayoutElement {
        val effectiveKeys = data.effectiveBrandTokens(context)
        val tiles = batch.recoverBrandTiles(effectiveKeys)
        val rawBrandTiles = effectiveKeys.mapNotNull { token -> tiles[token]?.brandTile }
        val brandTilesWithImpressionId = impressionsRecorder.populateImpressionIdsForBrandTiles(rawBrandTiles)
        return LayoutElement(
            type = type,
            placement = placement,
            displayPage = context.displayPage,
            platform = platform,
            categoryPageIdentifier = categoryPageIdentifier,
            retailerIdentifier = retailerIdentifier,
            recommenderClassName = data.recommenderClassName,
            mainText = mainText,
            mainTextColor = mainTextColor,
            onClickEventName = data.onClickEventName,
            loggingData = loggingData,
            tokens = effectiveKeys.map { it.id },
            layoutElementData = brandTilesWithImpressionId.map { brandTile ->
                LayoutElementData(brandTile = brandTile)
            },
        )
    }
}

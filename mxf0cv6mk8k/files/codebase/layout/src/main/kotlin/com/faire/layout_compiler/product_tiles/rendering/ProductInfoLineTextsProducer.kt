package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.ProductAvailabilityInfoProvider
import com.faire.enrichment.products.ProductAvailabilityInfoProvider.StockStatus
import com.faire.enrichment.products.QuickAddGenerator
import com.faire.enrichment.products.producers.ProductTileExpectedShippingDateResolver
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductInfoLineTexts
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NO_PER_STYLE_MIN_ORDER_QUANTITY = 0L

@Singleton
internal class ProductInfoLineTextsProducer @Inject constructor(
    private val quickAddGenerator: QuickAddGenerator,
    private val productAvailabilityInfoProvider: ProductAvailabilityInfoProvider,
    private val productTileExpectedShippingDateResolver: ProductTileExpectedShippingDateResolver,
) : Producer {
    @Produces
    fun produces(
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ProductInfoLineTexts>> {
        return tiles.mapValues { (_, containerTiles) ->
            containerTiles.mapNotNull { tile ->
                tile.product?.token?.let { it.toToken<PRODUCT>() to infoLineTexts(tile) }
            }.toMap()
        }
    }

    private fun infoLineTexts(tile: ProductTileData): ProductInfoLineTexts {
        val product = tile.product ?: return ProductInfoLineTexts(
            caseSizeText = null,
            availabilityInfo = null,
            expectedShippingDate = null,
        )
        return ProductInfoLineTexts(
            caseSizeText = caseSizeText(product),
            availabilityInfo = availabilityInfo(product),
            expectedShippingDate = productTileExpectedShippingDateResolver.resolve(
                expectedShipDate = product.expectedShipDate,
                expectedShipWindowDays = product.expectedShipWindowDays,
                preorderable = product.preorderable == true,
                hasAts = product.hasAts == true,
                hasMixedShipDates = product.hasMixedShipDates == true,
                canViewPreorderable = product.canViewPreorderable == true,
                inStockLeadTimeText = null, // TODO: implement to support per-container variations
            ),
        )
    }

    private fun caseSizeText(product: ProductTileData.Product): String? {
        val unitMultiplier = product.caseSizeUnitMultiplier ?: return null
        return quickAddGenerator.getCaseSizeText(
            hasPrepacksAvailable = product.hasPrepacksAvailable == true,
            perStyleMinOrderQuantity = product.perStyleMinOrderQuantity ?: NO_PER_STYLE_MIN_ORDER_QUANTITY,
            unitMultiplier = unitMultiplier,
        )
    }

    private fun availabilityInfo(product: ProductTileData.Product): String? {
        return productAvailabilityInfoProvider.getAvailabilityInfoText(
            hasMixedShipDates = product.hasMixedShipDates == true,
            isPreorderable = product.preorderable == true,
            stockStatus = stockStatus(product),
        )
    }

    private fun stockStatus(product: ProductTileData.Product): StockStatus? {
        val lifecycleState = product.lifecycleState ?: return null
        val caseSize = product.singleOptionUnitMultiplier ?: product.caseSizeUnitMultiplier ?: return null
        return StockStatus(
            lifecycleState = lifecycleState,
            state = product.state,
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
            onlyProductOptionAvailableUnits = product.singleOptionAvailableUnits,
            caseSize = caseSize,
        )
    }
}

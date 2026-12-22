package com.faire.layout_compiler.rendering

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData

private val duplicateImpressionIdLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_TILE))

internal object ContainerSectionRenderer {
    fun <T : Any> renderEach(
        containers: Map<ContainerKey, ProductTileContainerData>,
        render: (ContainerKey, ProductTileContainerData) -> T?,
    ): Map<ContainerKey, T> {
        return containers.mapNotNull { (containerKey, container) ->
            renderContainer(
                containerKey = containerKey,
                productArea = container.productArea,
            ) { render(containerKey, container) }
        }.toMap()
    }

    fun <T : Any> renderEach(
        containers: Map<ContainerKey, ProductTileContainerData>,
        tiles: Map<ContainerKey, List<ProductTileData>>,
        render: (ContainerKey, List<ProductTileData>) -> T?,
    ): Map<ContainerKey, T> {
        return tiles.mapNotNull { (containerKey, containerTiles) ->
            renderContainer(
                containerKey = containerKey,
                productArea = containers[containerKey]?.productArea,
            ) { render(containerKey, containerTiles) }
        }.toMap()
    }

    fun <T> associateByImpressionId(
        tiles: List<ProductTileData>,
        warningLogger: SlowLogger = duplicateImpressionIdLogger,
        render: (impressionId: String, tile: ProductTileData) -> T,
    ): Map<String, T> {
        return buildMap(tiles.size) {
            for (tile in tiles) {
                val impressionId = tile.product?.impressionId ?: continue
                if (impressionId in this) {
                    warningLogger.warn(
                        key = "duplicate-product-tile-impression-id",
                        messageSupplier = { "Product tiles share an impression ID; keeping the first tile" },
                        metadataSupplier = { CustomLogDetails.metadata("impressionId" to impressionId) },
                    )
                    continue
                }
                put(impressionId, render(impressionId, tile))
            }
        }
    }

    private fun <T : Any> renderContainer(
        containerKey: ContainerKey,
        productArea: ProductArea?,
        render: () -> T?,
    ): Pair<ContainerKey, T>? {
        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = containerKey.value,
            step = RecommenderStep.RENDER_PRODUCT_TILES,
            productArea = productArea,
        ) { render() }
            ?.let { containerKey to it }
    }
}

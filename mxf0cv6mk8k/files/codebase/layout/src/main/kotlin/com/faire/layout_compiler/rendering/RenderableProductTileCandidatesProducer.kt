package com.faire.layout_compiler.rendering

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.withLabelsFrom
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.rendering.metrics.ProductTileMissingImpressionIdMetric
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_TILE))

@Singleton
internal class RenderableProductTileCandidatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
    ): Map<ContainerKey, List<ProductTileData>> {
        return ContainerSectionRenderer.renderEach(containers) { containerKey, container ->
            container.tiles
                .asSequence()
                .filter { tile -> tile.product?.token != null }
                .filter { tile -> hasImpressionId(containerKey, container, tile) }
                .take(container.configuration.maxTilesToShow ?: Int.MAX_VALUE)
                .toList()
        }
    }

    private fun hasImpressionId(
        containerKey: ContainerKey,
        container: ProductTileContainerData,
        tile: ProductTileData,
    ): Boolean {
        if (tile.product?.impressionId != null) {
            return true
        }
        slowLogger.error(
            key = "missing-product-tile-impression-id",
            messageSupplier = { "Product tile has no impression ID; dropping it from rendering" },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    "containerKey" to containerKey.value,
                    "productToken" to tile.product?.token.orEmpty(),
                )
            },
        )
        ProductTileMissingImpressionIdMetric.withLabelsFrom(container.productArea).increment(
            ProductTileMissingImpressionIdMetric.Labels.CONTAINER_KEY withValue containerKey.value,
        )
        return false
    }
}

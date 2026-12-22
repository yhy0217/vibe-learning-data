package com.faire.layout_compiler.rendering

import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData

internal object TestContainers {
    fun forTiles(
        tiles: Map<ContainerKey, List<ProductTileData>>,
        productArea: ProductArea = ProductArea.PRODUCT_TILE,
    ): Map<ContainerKey, ProductTileContainerData> {
        return tiles.mapValues { (key, containerTiles) ->
            ProductTileContainerData(
                containerKey = key,
                configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
                productArea = productArea,
                tiles = containerTiles,
            )
        }
    }

    fun <T> sectionsForTiles(
        tiles: Map<ContainerKey, List<ProductTileData>>,
        section: (ProductTileData) -> T,
    ): Map<ContainerKey, Map<String, T>> {
        return tiles.mapValues { (_, containerTiles) ->
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { _, tile -> section(tile) }
        }
    }
}

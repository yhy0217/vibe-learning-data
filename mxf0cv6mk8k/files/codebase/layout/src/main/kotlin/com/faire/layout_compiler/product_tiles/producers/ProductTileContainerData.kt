package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData

data class ProductTileContainerData(
    val containerKey: ContainerKey,
    val configuration: ContainerConfiguration,
    val productArea: ProductArea,
    val tiles: List<ProductTileData>,
)

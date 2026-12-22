package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey

data class ProductContainerEnrichmentInput(
    val containerKey: ContainerKey,
    val configuration: ContainerConfiguration,
    val productArea: ProductArea,
    val products: List<ProductForEnrichment>,
)

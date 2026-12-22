package com.faire.layout_compiler.product_tiles.producers

import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout.products.ProductTileImageCarouselFields
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The image carousel config each container's tiles use, taken from the container's media policy. A container whose
 * policy does not enable the carousel has no entry and shows none.
 */
@Singleton
class ImageCarouselConfigProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
    ): Map<ContainerKey, ProductTileData.ResponsiveImageCarouselConfig> {
        return containers.mapNotNull { (containerKey, container) ->
            val policy = container.configuration.productTilePolicy.media.imageCarousel
            if (!policy.enabled) return@mapNotNull null

            val config = ProductTileImageCarouselFields.enabledOnMobileAndAboveOffDesktop(
                loop = policy.loop,
                dots = policy.dots,
            ).imageCarousel?.toProductTileData()
            config?.let { containerKey to it }
        }.toMap()
    }
}

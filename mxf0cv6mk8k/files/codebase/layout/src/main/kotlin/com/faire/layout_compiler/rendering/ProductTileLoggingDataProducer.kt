package com.faire.layout_compiler.rendering

import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.BadgeList
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTileLoggingDataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        badgeLists: Map<ContainerKey, Map<String, BadgeList?>>,
    ): Map<ContainerKey, Map<String, ProductTileData.LoggingData>> {
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val containerBadgeLists = badgeLists[containerKey]
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { impressionId, _ ->
                ProductTileData.LoggingData(
                    badges = containerBadgeLists?.get(impressionId)?.badges.orEmpty().map { badge ->
                        ProductTileData.LoggedBadge(
                            priority = badge.priority,
                            type = badge.type,
                            displayToUser = badge.displayToUser,
                        )
                    },
                )
            }
        }
    }
}

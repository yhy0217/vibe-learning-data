package com.faire.layout_compiler.product_tiles.rendering

import com.faire.badges.BadgeCreatedCounterMetric
import com.faire.badges.policy.BadgeCandidates
import com.faire.badges.policy.BadgeSelector
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.layout_compiler.rendering.ContainerSectionRenderer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.BadgeList
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_TILE))

/** Selects each container's badges from its badge policy by impression ID, keeping badges hidden from the shopper. */
@Singleton
internal class ProductTileBadgeListsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        badgeCandidates: Result<Map<Token<PRODUCT>, BadgeCandidates>>,
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
    ): Map<ContainerKey, Map<String, BadgeList?>> {
        val candidatesByProductToken = badgeCandidates.getOrElse { failure ->
            slowLogger.warn("badge-candidate-lookup-failed", failure) {
                "Badge candidate lookup failed; rendering product tiles without badges"
            }
            return mapOf()
        }

        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val policy = containers.getValue(containerKey).configuration.productTilePolicy.badges
            val selectedBadgeLists = containerTiles.asSequence()
                .mapNotNull { tile -> tile.product?.token?.toToken<PRODUCT>() }
                .distinct()
                .mapNotNull { productToken ->
                    candidatesByProductToken[productToken]?.let { productToken to BadgeSelector.select(it, policy) }
                }
                .toMap()
            BadgeCreatedCounterMetric.recordBadgesCreated(selectedBadgeLists.values)
            ContainerSectionRenderer.associateByImpressionId(containerTiles) { _, tile ->
                tile.product?.token?.toToken<PRODUCT>()?.let(selectedBadgeLists::get)
            }
        }
    }
}

package com.faire.layout_compiler.rendering

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileActions
import com.faire.proto.tiles.presentation.RenderableProductTileAdDisclaimer
import com.faire.proto.tiles.presentation.RenderableProductTileBadgesSection
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_TILE))

@Singleton
internal class RenderableProductTilesProducer @Inject constructor() : Producer {
    // TODO(RachelWiens): Update this to pull in the other rendering inputs as the graph gets built
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        layouts: Map<ContainerKey, RenderableProductTileLayout>,
        mediaSections: Map<ContainerKey, Map<String, RenderableProductTileMediaSection?>>,
        badgesSections: Map<ContainerKey, Map<String, RenderableProductTileBadgesSection?>>,
        adDisclaimers: Map<ContainerKey, Map<String, RenderableProductTileAdDisclaimer?>>,
        brandInfoSections: Map<ContainerKey, Map<String, RenderableProductTileBrandInfoSection?>>,
        metadataSections: Map<ContainerKey, Map<String, RenderableProductTileMetadata>>,
        actionSections: Map<ContainerKey, Map<String, RenderableProductTileActions?>>,
        loggingData: Map<ContainerKey, Map<String, ProductTileData.LoggingData>>,
    ): Map<ContainerKey, List<RenderedProductTile>> {
        return ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            val layout = layouts[containerKey] ?: return@renderEach null
            val media = mediaSections[containerKey] ?: return@renderEach null
            val adDisclaimer = adDisclaimers[containerKey] ?: return@renderEach null
            val brandInfo = brandInfoSections[containerKey] ?: return@renderEach null
            val metadata = metadataSections[containerKey] ?: return@renderEach null
            val actions = actionSections[containerKey] ?: return@renderEach null
            val badges = badgesSections[containerKey]
            val containerLoggingData = loggingData[containerKey]
            if (containerLoggingData == null) {
                slowLogger.warn(
                    key = "missing-product-tile-logging-data",
                    messageSupplier = { "Product tile impression logging data is missing; rendering with empty data" },
                    metadataSupplier = { CustomLogDetails.metadata("containerKey" to containerKey.value) },
                )
            }

            ContainerSectionRenderer.associateByImpressionId(containerTiles) { impressionId, _ ->
                RenderedProductTile(
                    tile = RenderableProductTile(
                        layout = layout,
                        media = media.getValue(impressionId),
                        badges = badges?.getValue(impressionId),
                        brandInfo = brandInfo.getValue(impressionId),
                        adDisclaimer = adDisclaimer.getValue(impressionId),
                        metadata = metadata.getValue(impressionId),
                        actions = actions.getValue(impressionId),
                    ),
                    loggingData = containerLoggingData?.getValue(impressionId) ?: ProductTileData.LoggingData(),
                )
            }.values.toList()
        }
    }
}

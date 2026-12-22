package com.faire.layout_compiler.product_tiles.producers

import com.faire.enrichment.products.SearchContainerVerticalImageChecker
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.MediaAspectRatio
import com.faire.layout.product_tiles.presentation.toProto
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Decides from each container's media policy alone whether its tiles render portrait. It is its own node so the crop
 * and the aspect ratio read one decision per container instead of each querying the vertical image checker.
 */
@Singleton
class ContainerPortraitProducer @Inject internal constructor(
    private val searchContainerVerticalImageChecker: SearchContainerVerticalImageChecker,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        adaptivePortraitContext: AdaptivePortraitContext? = null,
    ): Map<ContainerKey, Boolean> {
        return containers.mapValues { (_, container) -> isPortrait(container, adaptivePortraitContext) }
    }

    private fun isPortrait(container: ProductTileContainerData, adaptivePortraitContext: AdaptivePortraitContext?): Boolean {
        return when (container.configuration.productTilePolicy.media.aspectRatio) {
            MediaAspectRatio.PORTRAIT -> true
            MediaAspectRatio.SQUARE,
            MediaAspectRatio.DEFAULT,
            -> false
            MediaAspectRatio.ADAPTIVE_PORTRAIT -> showsAdaptivePortrait(container, adaptivePortraitContext)
        }
    }

    /**
     * Mirrors the legacy search vertical-tiles decision and must stay in sync with it:
     * - [com.faire.enrichment.products.producers.SearchProductTileImageOrientationProducer]: no products means no
     *   portrait. Its `predeterminedShowVerticalTiles` is not mirrored because only streamed legacy search sets it.
     * - `SearchPageProductEnricher.discoverSearchRenderingConfigContext`: no cache key means no portrait, and the
     *   threshold comes from [LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE].
     *
     * The threshold, cache and page-1 reuse come from [SearchContainerVerticalImageChecker] itself.
     */
    private fun showsAdaptivePortrait(container: ProductTileContainerData, context: AdaptivePortraitContext?): Boolean {
        if (context == null || container.tiles.isEmpty()) return false

        return searchContainerVerticalImageChecker.shouldShowVerticalImages(
            cacheKey = "${context.cacheKey}:${container.containerKey.value}",
            pageNumber = context.pageNumber,
            images = container.tiles.mapNotNull { it.bestImage?.toProto() },
            thresholdPercentage = settings.get(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE),
            container = SearchContainerVerticalImageChecker.Container.MAIN,
        )
    }
}

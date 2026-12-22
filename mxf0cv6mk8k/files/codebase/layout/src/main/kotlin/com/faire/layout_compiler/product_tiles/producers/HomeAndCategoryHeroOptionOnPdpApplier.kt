package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.PreserveHeroOptionOnPdpResolver
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.product_tiles.ProductTileSetting.PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Search's hero-option preservation for the home feed and category grids, behind
 * [PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217]. When a multi-option tile has no default option and its hero
 * is one of its option images, both arms assign the setting on tile click, and treatment also sets
 * `selectedProductOptionToken` so the product page opens on that option.
 */
@Singleton
internal class HomeAndCategoryHeroOptionOnPdpApplier @Inject constructor(
    private val settings: Settings,
    private val preserveHeroOptionOnPdpResolver: PreserveHeroOptionOnPdpResolver,
) {
    fun apply(
        tiles: List<ProductTileData>,
        retailerSessionData: RetailerSessionData,
        container: ProductSurfaceContainer,
    ): List<ProductTileData> {
        val isTreatment = settings.get(retailerSessionData, PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217)
        return tiles.map { tile ->
            if (tile.selectedProductOptionToken != null) return@map tile
            val decision = preserveHeroOptionOnPdpResolver.resolve(
                isEligible = true,
                retailerSessionData = retailerSessionData,
                optionCount = tile.optionImages.size,
            )
            val matchedOptionToken = tile.bestImage
                ?.takeIf { decision.inferSelectedOptionFromHero }
                ?.let { hero -> ProductHeroOptionMatcher.matchingOptionToken(tile, hero) }
            preserveHeroOptionOnPdpResolver.recordOutcome(
                decision = decision,
                container = container,
                inferredHeroOptionMatch = matchedOptionToken != null,
            )
            if (matchedOptionToken == null) return@map tile

            tile.copy(
                selectedProductOptionToken = matchedOptionToken.takeIf { isTreatment },
                settingsToAssignOnClick = tile.settingsToAssignOnClick +
                    PRESERVE_HERO_OPTION_ON_PDP_HOME_AND_CATEGORY_261217.name,
            )
        }
    }
}

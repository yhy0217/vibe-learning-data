package com.faire.layout.see_more

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.SeeMoreLayoutRequest
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches the layout for SeeMore page
 */
@TagProductArea(ProductArea.SEE_MORE_PAGE)
@Singleton
class MigratedSeeMoreLayoutFetcher @Inject internal constructor(
    private val seeMoreLayoutCompiler: MigratedSeeMoreLayoutCompiler,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) : SeeMoreLayoutFetcher {

    override fun getSDUIPage(
        identifier: String,
        seeMoreRecommenderType: SeeMoreRecommenderType,
    ): ViewLayout {
        val response = seeMoreLayoutCompiler.getSDUIPage(
            request = SeeMoreLayoutRequest(seeMoreRecommenderType = seeMoreRecommenderType),
            identifier = identifier,
        )

        return updateHorizontalPadding(response)
    }

    private fun updateHorizontalPadding(
        viewLayout: ViewLayout,
    ): ViewLayout {
        val sessionData = sessionDataProvider.get()
        val isGridImmersionEnabled = RetailerSessionData.fromSessionData(sessionData)?.let { retailerSessionData ->
            settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false

        val responsiveSpacing = ProductListingGridStyleResolver.screenEdgePadding(
            isGridImmersionEnabled = isGridImmersionEnabled,
            tabletPageGutter = Spacing.XL,
            desktopPageGutter = Spacing.XXL,
        )

        return viewLayout.copy(
            content = viewLayout.content.map { section ->
                section.copy(
                    style = section.style?.copy(
                        responsiveHorizontalPadding = responsiveSpacing,
                    ) ?: SectionStyle(
                        responsiveHorizontalPadding = responsiveSpacing,
                    ),
                )
            },
        )
    }
}

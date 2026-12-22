package com.faire.layout.home_feed

import com.faire.proto.data.Tile

internal data class HomepageFeedProductTileVariantFields(
    val variant: Tile.ProductTileVariant,
    val responsiveVariant: Tile.ResponsiveProductTileVariant?,
) {
    companion object {
        fun forRequest(
            isMobileApp: Boolean,
            isCondensedHomepageTilesEnabled: Boolean,
        ): HomepageFeedProductTileVariantFields {
            if (!isCondensedHomepageTilesEnabled) {
                return HomepageFeedProductTileVariantFields(
                    variant = Tile.ProductTileVariant.DISCOVERY_TILE,
                    responsiveVariant = null,
                )
            }

            if (isMobileApp) {
                return HomepageFeedProductTileVariantFields(
                    variant = Tile.ProductTileVariant.CONDENSED,
                    responsiveVariant = null,
                )
            }

            return HomepageFeedProductTileVariantFields(
                variant = Tile.ProductTileVariant.DISCOVERY_TILE,
                responsiveVariant = Tile.ResponsiveProductTileVariant(
                    mobileAndAbove = Tile.ProductTileVariant.CONDENSED,
                    tabletAndAbove = Tile.ProductTileVariant.DISCOVERY_TILE,
                ),
            )
        }
    }
}

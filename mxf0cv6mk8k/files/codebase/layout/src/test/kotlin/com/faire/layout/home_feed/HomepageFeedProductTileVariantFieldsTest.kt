package com.faire.layout.home_feed

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Tile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomepageFeedProductTileVariantFieldsTest {
    @Test
    fun `web with condensed experiment uses responsive variant`() {
        val fields = HomepageFeedProductTileVariantFields.forRequest(
            isMobileApp = false,
            isCondensedHomepageTilesEnabled = true,
        )

        assertThat(fields.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
        assertThat(fields.responsiveVariant).isEqualTo(
            Tile.ResponsiveProductTileVariant(
                mobileAndAbove = Tile.ProductTileVariant.CONDENSED,
                tabletAndAbove = Tile.ProductTileVariant.DISCOVERY_TILE,
            ),
        )
    }

    @Test
    fun `native app with condensed experiment uses single condensed variant`() {
        val fields = HomepageFeedProductTileVariantFields.forRequest(
            isMobileApp = true,
            isCondensedHomepageTilesEnabled = true,
        )

        assertThat(fields.variant).isEqualTo(Tile.ProductTileVariant.CONDENSED)
        assertThat(fields.responsiveVariant).isNull()
    }

    @Test
    fun `control uses discovery variant without responsive variant`() {
        val fields = HomepageFeedProductTileVariantFields.forRequest(
            isMobileApp = false,
            isCondensedHomepageTilesEnabled = false,
        )

        assertThat(fields.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
        assertThat(fields.responsiveVariant).isNull()
    }
}

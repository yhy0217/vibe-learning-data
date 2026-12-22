package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class ProductTileImageCarouselExperimentFactoryTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true) {
        every { this@mockk.retailerToken } returns this@ProductTileImageCarouselExperimentFactoryTest.retailerToken
    }
    private val settings = mockk<Settings>()
    private val retailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>()
    private val carouselExperimentFactory = ProductTileImageCarouselExperimentFactory(retailerMilestoneDataLoader)

    private fun leanTile(imageCount: Int): LeanProductTile {
        return LeanProductTile(images = List(imageCount) { index -> Image(url = "https://example.com/$index") })
    }

    @Test
    fun `firstCarouselTileIndex finds the first tile with more than one image`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true

        val experiment = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = listOf(leanTile(1), leanTile(2), leanTile(2)),
            isFirstPage = true,
            hintSeenCount = 0L,
        )

        assertThat(experiment.firstCarouselTileIndex).isEqualTo(1)
    }

    @Test
    fun `firstCarouselTileIndex is -1 when no tile has more than one image`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true

        val experiment = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = listOf(leanTile(1), leanTile(1)),
            isFirstPage = true,
            hintSeenCount = 0L,
        )

        assertThat(experiment.firstCarouselTileIndex).isEqualTo(-1)
    }

    @Test
    fun `showHintOnFirstTile is true only on the first page when tile 0 has multiple images and hint unseen`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true

        val experiment = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = listOf(leanTile(2)),
            isFirstPage = true,
            hintSeenCount = 0L,
        )

        assertThat(experiment.showHintOnFirstTile).isTrue()
    }

    @Test
    fun `showHintOnFirstTile is false when the hint has already been seen`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true

        val experiment = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = listOf(leanTile(2)),
            isFirstPage = true,
            hintSeenCount = 5L,
        )

        assertThat(experiment.showHintOnFirstTile).isFalse()
    }

    @Test
    fun `applyToTile leaves the tile unchanged when the carousel setting is disabled`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = false,
            firstCarouselTileIndex = 0,
            showHintOnFirstTile = true,
        )
        val tile = leanTile(2)

        val result = experiment.applyToTile(tile, tileIndex = 0)

        assertThat(result).isEqualTo(tile)
    }

    @Test
    fun `applyToTile enables the carousel and shows the hint only on tile 0`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = 0,
            showHintOnFirstTile = true,
        )

        val firstTile = experiment.applyToTile(leanTile(2), tileIndex = 0)
        val secondTile = experiment.applyToTile(leanTile(2), tileIndex = 1)

        assertThat(firstTile.imageCarousel!!.mobileAndAbove!!.enabled).isTrue()
        assertThat(firstTile.imageCarousel!!.mobileAndAbove!!.showHint).isTrue()
        assertThat(secondTile.imageCarousel!!.mobileAndAbove!!.showHint).isFalse()
    }

    @Test
    fun `assignmentOnViewActions is empty for a tile other than firstCarouselTileIndex`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = 1,
            showHintOnFirstTile = false,
        )

        val actions = experiment.assignmentOnViewActions(tileIndex = 0, isMobileApp = false)

        assertThat(actions).isEmpty()
    }

    @Test
    fun `assignmentOnViewActions assigns the carousel experiment on firstCarouselTileIndex`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = 1,
            showHintOnFirstTile = false,
        )

        val actions = experiment.assignmentOnViewActions(tileIndex = 1, isMobileApp = false)

        assertThat(actions.mapNotNull { it.assignSetting?.settingName }).contains(
            MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name,
        )
    }

    @Test
    fun `assignmentOnViewActions includes the hint-seen milestone only when the hint is showing on tile 0`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = 0,
            showHintOnFirstTile = true,
        )

        val actions = experiment.assignmentOnViewActions(tileIndex = 0, isMobileApp = false)

        assertThat(actions.mapNotNull { it.recordMilestone }).hasSize(1)
    }

    @Test
    fun `getHintSeenCount delegates to the retailer milestone loader`() {
        every {
            retailerMilestoneDataLoader.getRetailerMilestone(retailerToken, any())
        } returns null

        val count = carouselExperimentFactory.getHintSeenCount(
            retailerToken = retailerToken,
            isMobileApp = false,
        )

        assertThat(count).isEqualTo(0L)
    }

    @Test
    fun `createFromProductTileData matches create for the same tiles`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true
        val tiles = listOf(leanTile(1), leanTile(3), leanTile(2))

        val fromLean = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = tiles,
            isFirstPage = true,
            hintSeenCount = 0L,
        )
        val fromData = carouselExperimentFactory.createFromProductTileData(
            settings = settings,
            retailerSessionData = retailerSessionData,
            productTiles = tiles.map { it.toProductTileData() },
            isFirstPage = true,
            hintSeenCount = 0L,
        )

        assertThat(fromData).isEqualTo(fromLean)
    }

    @Test
    fun `applyToTile on product tile data matches the lean overload`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = 0,
            showHintOnFirstTile = true,
        )

        val fromLean = experiment.applyToTile(leanTile(2), tileIndex = 0)
        val fromData = experiment.applyToTile(leanTile(2).toProductTileData(), tileIndex = 0)

        assertThat(fromData).isEqualTo(fromLean.toProductTileData())
    }

    @Test
    fun `applyToTile on product tile data leaves the tile unchanged when the carousel setting is disabled`() {
        val experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = false,
            firstCarouselTileIndex = 0,
            showHintOnFirstTile = true,
        )
        val tile = leanTile(2).toProductTileData()

        assertThat(experiment.applyToTile(tile, tileIndex = 0)).isEqualTo(tile)
    }
}

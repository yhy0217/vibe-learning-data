package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout.products.ProductTileImageCarouselFields
import com.faire.layout.products.ProductTileImageCarouselHintContext
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Action
import com.faire.proto.data.LeanProductTile
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Creates the per-request [ProductTileImageCarouselExperimentData] shared by any product-tile grid
 * recommender: which tile gets the multi-image carousel enabled, which tile carries the
 * experiment's assign/milestone onView actions, and the hint-seen-count fetch that feeds
 * [ProductTileImageCarouselFields.shouldShowHintOnFirstTile].
 */
@Singleton
class ProductTileImageCarouselExperimentFactory @Inject internal constructor(
    private val retailerMilestoneDataLoader: RetailerMilestoneDataLoader,
) {
    /** Clear [allowHint] on surfaces that enable the carousel but never animate the swipe hint. */
    fun create(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
        leanProductTiles: List<LeanProductTile>,
        isFirstPage: Boolean,
        hintSeenCount: Long,
        allowHint: Boolean = true,
    ): ProductTileImageCarouselExperimentData {
        return createFromImageCounts(
            settings = settings,
            retailerSessionData = retailerSessionData,
            imageCounts = leanProductTiles.map { it.images.size },
            isFirstPage = isFirstPage,
            hintSeenCount = hintSeenCount,
            allowHint = allowHint,
        )
    }

    /** [ProductTileData] counterpart of the [LeanProductTile] overload. */
    fun createFromProductTileData(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
        productTiles: List<ProductTileData>,
        isFirstPage: Boolean,
        hintSeenCount: Long,
        allowHint: Boolean = true,
    ): ProductTileImageCarouselExperimentData {
        return createFromImageCounts(
            settings = settings,
            retailerSessionData = retailerSessionData,
            imageCounts = productTiles.map { it.images.size },
            isFirstPage = isFirstPage,
            hintSeenCount = hintSeenCount,
            allowHint = allowHint,
        )
    }

    private fun createFromImageCounts(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
        imageCounts: List<Int>,
        isFirstPage: Boolean,
        hintSeenCount: Long,
        allowHint: Boolean,
    ): ProductTileImageCarouselExperimentData {
        return ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602),
            firstCarouselTileIndex = imageCounts.indexOfFirst { it > 1 },
            showHintOnFirstTile = allowHint && ProductTileImageCarouselFields.shouldShowHintOnFirstTile(
                firstTileImageCount = imageCounts.firstOrNull() ?: 0,
                isFirstPage = isFirstPage,
                hintSeenCount = hintSeenCount,
            ),
        )
    }

    fun getHintSeenCount(
        retailerToken: Token<RETAILER>,
        isMobileApp: Boolean,
    ): Long {
        return ProductTileImageCarouselHintContext.getHintSeenCount(
            retailerMilestoneDataLoader = retailerMilestoneDataLoader,
            retailerToken = retailerToken,
            isMobileApp = isMobileApp,
        )
    }
}

/**
 * Operates on [LeanProductTile]s before the [com.faire.proto.data.Tile] is built, matching how FPS
 * grid recommenders enrich the lean tile ahead of building it via `FpsProductTileFactory`.
 *
 * Experiment assignment stays on the first multi-image tile so only retailers who can see a
 * carousel are bucketed; hint and milestone are scoped to tile 0 when it has more than one image.
 */
data class ProductTileImageCarouselExperimentData(
    val isImageCarouselEnabled: Boolean,
    val firstCarouselTileIndex: Int,
    val showHintOnFirstTile: Boolean,
) {
    fun applyToTile(leanProductTile: LeanProductTile, tileIndex: Int): LeanProductTile {
        if (!isImageCarouselEnabled) return leanProductTile
        return leanProductTile.copy(imageCarousel = carouselConfig(tileIndex))
    }

    /** [ProductTileData] counterpart of the [LeanProductTile] overload. */
    fun applyToTile(productTile: ProductTileData, tileIndex: Int): ProductTileData {
        if (!isImageCarouselEnabled) return productTile
        return productTile.copy(imageCarouselConfig = carouselConfig(tileIndex)?.toProductTileData())
    }

    private fun carouselConfig(tileIndex: Int): LeanProductTile.ResponsiveProductTileImageCarouselConfig? {
        return ProductTileImageCarouselFields.enabledOnMobileAndAboveOffDesktop(
            loop = true,
            dots = true,
            showHint = showHintOnFirstTile && tileIndex == 0,
        ).imageCarousel
    }

    fun assignmentOnViewActions(tileIndex: Int, isMobileApp: Boolean): List<Action> {
        if (tileIndex != firstCarouselTileIndex) return listOf()
        return ProductTileImageCarouselFields.carouselOnViewActions(
            isMobileApp = isMobileApp,
            includeMilestone = isImageCarouselEnabled && showHintOnFirstTile && tileIndex == 0,
        )
    }

    /**
     * The actions for [firstCarouselTileIndex], for callers that already hold that tile rather than walking
     * every tile through [assignmentOnViewActions].
     */
    fun firstCarouselTileOnViewActions(isMobileApp: Boolean): List<Action> =
        assignmentOnViewActions(tileIndex = firstCarouselTileIndex, isMobileApp = isMobileApp)
}

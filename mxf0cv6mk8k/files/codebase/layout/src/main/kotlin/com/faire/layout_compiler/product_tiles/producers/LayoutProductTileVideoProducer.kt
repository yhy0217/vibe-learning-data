package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product.ProductTileVideoFetcher
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MISSING_TILE_VIDEO_LOG_KEY = "layout-product-tile-video-missing"
private const val MAX_LOGGED_MISSING_PRODUCTS = 10

private val logger = Logger.getLogger(ProductArea.PRODUCT_TILE)
private val slowLogger = SlowLogger(logger)

/**
 * Resolves the videos for the [ProductForEnrichment]s search marked as video tiles.
 *
 * Only marked products are looked up, so an unmarked request costs nothing. A marked product with no playable video
 * falls back to its static image; that is a data-freshness gap (video deleted or unpublished after the search index
 * was built) rather than an expected outcome, so it is reported.
 */
@Singleton
internal class LayoutProductTileVideoProducer @Inject constructor(
    private val productTileVideoFetcher: ProductTileVideoFetcher,
) : Producer {
    @Produces
    fun produces(products: List<ProductForEnrichment>): ProductTileVideoUrls {
        val markedProductTokens = products
            .filter { it.mediaAssetOverride?.format == AUTOPLAY_VIDEO }
            .mapToSet { it.token }

        if (markedProductTokens.isEmpty()) {
            return ProductTileVideoUrls(mapOf())
        }

        val urlsByProductToken = productTileVideoFetcher.getTileVideoUrls(markedProductTokens)
        logMissingVideos(markedProductTokens - urlsByProductToken.keys)

        return ProductTileVideoUrls(urlsByProductToken)
    }

    /**
     * Throttled on a static key: this fires per request whenever the search index is ahead of the video replica, so an
     * unthrottled log would scale with traffic rather than with the size of the gap. Only a bounded sample of the
     * tokens is attached; [CustomLogDetails] carries the count so the true scale is still queryable.
     */
    private fun logMissingVideos(productTokens: Set<Token<PRODUCT>>) {
        if (productTokens.isEmpty()) {
            return
        }

        slowLogger.error(
            MISSING_TILE_VIDEO_LOG_KEY,
            { "[VideoAds] No playable video for products marked as video tiles" },
        ) {
            CustomLogDetails.metadata(
                "missingTileVideoCount" to productTokens.size,
                "missingTileVideoProductTokens" to productTokens.take(MAX_LOGGED_MISSING_PRODUCTS).map { it.id },
            )
        }
    }
}

/** Playable video urls for the products that should render as video tiles; absent means "static image". */
data class ProductTileVideoUrls(val byProductToken: Map<Token<PRODUCT>, String>)

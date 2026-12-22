package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.LayoutServiceSetting.ADS_SLIDESHOW_SLIDE_DURATION_MS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileVideoUrls
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_SLIDESHOW
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.INTERACTIVE_VIDEO
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.MEDIA_ASSET_FORMAT_UNKNOWN
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.STATIC_IMAGE
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** The video or slideshow a tile renders in place of its static image. At most one is set per product. */
internal data class ProductTileNonImageMedia(
    val bestVideo: ProductTileData.Video? = null,
    val slideshow: RenderableProductTileMediaSection.Slideshow? = null,
)

/**
 * Only products that search or ads marked as autoplay video or slideshow get an override; everything else renders
 * its static image. The marking is per candidate, so the first marked candidate of a product token decides. A video
 * without a playable url falls back to the static image (the missing url is logged by the video producer), and the
 * hero is the video's poster.
 */
@Singleton
@RunOnRequestThread
internal class ProductTileMediaOverridesProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        pageProducts: List<ProductForEnrichment>,
        tileVideoUrls: ProductTileVideoUrls,
        imagesByProductToken: Map<Token<PRODUCT>, ProductTileImages>,
    ): Map<Token<PRODUCT>, ProductTileNonImageMedia> {
        val formatByProductToken = pageProducts
            .mapNotNull { product ->
                product.mediaAssetOverride?.format
                    ?.takeIf { it == AUTOPLAY_VIDEO || it == AUTOPLAY_SLIDESHOW }
                    ?.let { product.token to it }
            }
            .distinctBy { (productToken, _) -> productToken }
            .toMap()

        return formatByProductToken.mapNotNull { (productToken, format) ->
            val override = when (format) {
                AUTOPLAY_VIDEO -> tileVideoUrls.byProductToken[productToken]?.let { url ->
                    ProductTileNonImageMedia(
                        bestVideo = ProductTileData.Video(
                            url = url,
                            thumbnail = imagesByProductToken[productToken]?.bestImage,
                        ),
                    )
                }
                AUTOPLAY_SLIDESHOW -> ProductTileNonImageMedia(
                    slideshow = RenderableProductTileMediaSection.Slideshow(
                        slideDurationMillis = settings.get(ADS_SLIDESHOW_SLIDE_DURATION_MS),
                    ),
                )
                MEDIA_ASSET_FORMAT_UNKNOWN, STATIC_IMAGE, INTERACTIVE_VIDEO -> null
            }
            override?.let { productToken to it }
        }.toMap()
    }
}

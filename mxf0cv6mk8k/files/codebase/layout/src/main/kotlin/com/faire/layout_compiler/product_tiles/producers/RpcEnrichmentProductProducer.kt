package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.enrichment.products.EnrichmentProduct
import com.faire.enrichment.products.EnrichmentProductVariationData
import com.faire.enrichment.products.listing_quality.suggestion.EnrichmentProductExperimentationDecorator
import com.faire.enrichment.products.producers.EnrichmentProductOrientationApplier
import com.faire.enrichment.products.producers.ProductTileImageOrientationProducer
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutServiceSetting.ADS_SLIDESHOW_SLIDE_DURATION_MS
import com.faire.layout.ProductForEnrichment
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.ProductAttributeHelpers
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_SLIDESHOW
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_TILE)

/**
 * Produces [EnrichmentProduct]s from [ProductForEnrichment]s and [LayoutProduct]s.
 */
@Singleton
@RunOnRequestThread
internal class RpcEnrichmentProductProducer @Inject constructor(
    private val clock: Clock,
    private val impressionsRecorder: ImpressionsRecorder,
    private val productExperimentationLayoutDecorator: EnrichmentProductExperimentationDecorator,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        layoutProducts: List<LayoutProduct>,
        products: List<ProductForEnrichment>,
        optionCountByVariationTypeAndSwatchPreviewImages: Map<Token<TokenType.PRODUCT>, EnrichmentProductVariationData>,
        productContentSuggestions: Map<Token<TokenType.PRODUCT>, ApplicableProductContentSuggestion>,
        productTileImageOrientationDetail: ProductTileImageOrientationProducer.ProductTileImageOrientationDetail?,
        tileVideoUrls: ProductTileVideoUrls,
    ): List<EnrichmentProduct> {
        val layoutProductsMap = layoutProducts.associateBy { it.token }
        val enrichmentProducts = products.mapNotNull { product ->
            val layoutProduct = layoutProductsMap[product.token.id] ?: return@mapNotNull null
            val optionCountSwatchImagePair = optionCountByVariationTypeAndSwatchPreviewImages[product.token]
            val optionCountByVariationType = optionCountSwatchImagePair!!.optionCountByVariationType
            val swatchPreviewImages = optionCountSwatchImagePair.swatchPreviewImages

            val images = LayoutProductImages.orderedMediaImages(layoutProduct)
            val bestImage = LayoutProductImages.primaryImage(layoutProduct)

            EnrichmentProduct(
                impressionId = getImpressionId(product),
                token = product.token,
                brandToken = layoutProduct.brandToken!!.toToken(),
                productState = layoutProduct.state,
                images = images,
                bestImage = bestImage,
                suggestedHeroImage = null,
                expectedShipDate = layoutProduct.expectedShipDate,
                expectedShipWindowDays = layoutProduct.expectedShipWindowDays,
                hasPrepacksAvailable = layoutProduct.hasPrePacksAvailable == true,
                taxonomyTypeToken = layoutProduct.taxonomyTypeToken?.toToken(),
                isNew = ProductAttributeHelpers.isNewProduct(clock.currentDateTime(), layoutProduct.firstPurchasableAt),
                makerBestSeller = layoutProduct.makerBestSeller == true,
                perStyleMinOrderQuantity = layoutProduct.perStyleMinOrderQuantity,
                unitMultiplier = layoutProduct.unitMultiplier,
                isPromoted = product.isPromoted,
                promotedBy = product.promotedBy,
                brandReviewCount = null,
                optionCountByVariationType = optionCountByVariationType,
                swatchPreviewImages = swatchPreviewImages,
                tileVideoUrl = if (product.mediaAssetOverride?.format == AUTOPLAY_VIDEO) {
                    tileVideoUrls.byProductToken[product.token]
                } else {
                    null
                },
                slideshow = if (product.mediaAssetOverride?.format == AUTOPLAY_SLIDESHOW) {
                    RenderableProductTileMediaSection.Slideshow(
                        slideDurationMillis = settings.get(ADS_SLIDESHOW_SLIDE_DURATION_MS),
                    )
                } else {
                    null
                },
            )
        }
        return EnrichmentProductOrientationApplier.cropAndDecorate(
            products = enrichmentProducts,
            productTileImageOrientationDetail = productTileImageOrientationDetail,
            productContentSuggestions = productContentSuggestions,
            enrichmentProductExperimentationDecorator = productExperimentationLayoutDecorator,
        )
    }

    // We can remove this after verifying the following log never shows up in prod
    private fun getImpressionId(product: ProductForEnrichment): String {
        if (product.impressionId != null) return product.impressionId!!
        val newImpressionId = impressionsRecorder.generateImpressionId()
        logger.warn("[EnrichmentProduct] Missing impresison id for ${product.token} - generated $newImpressionId")
        return newImpressionId
    }
}

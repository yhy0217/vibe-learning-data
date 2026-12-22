package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUrlValidator
import com.faire.persistence.ReadSession
import com.faire.retailers.internal_service.InternalImage
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import kotlin.collections.get

/**
 * Class to match Shopify images to Faire images for a given product.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ShopifyToFaireImageMatcher @AssistedInject constructor(
    private val imageUrlValidator: ImageUrlValidator,
    @Assisted product: InternalProduct,
) {
    private val productLevelUrlToImage: Map<String, InternalImage>
    private val productLevelCdnImageHashToImage: Map<String, InternalImage>
    private val optionLevelUrlToImageByOptionToken: Map<Token<PRODUCT_OPTION>, Map<String, InternalImage>>
    private val optionLevelCdnImageHashToImageByOptionToken: Map<Token<PRODUCT_OPTION>, Map<String, InternalImage>>

    init {
        val productLevelUrlToImageMutable = mutableMapOf<String, InternalImage>()
        val productLevelCdnImageHashToImageMutable = mutableMapOf<String, InternalImage>()
        val optionLevelUrlToImageByOptionTokenMutable =
            mutableMapOf<Token<PRODUCT_OPTION>, MutableMap<String, InternalImage>>()
        val optionLevelCdnImageHashToImageByOptionTokenMutable =
            mutableMapOf<Token<PRODUCT_OPTION>, MutableMap<String, InternalImage>>()

        // Add product-level images
        populateImageMatchMapsForImages(
            urlToToken = productLevelUrlToImageMutable,
            cdnImageHashToToken = productLevelCdnImageHashToImageMutable,
            images = product.internalImages,
        )

        // Add option-level images, grouped by option token
        for (option in product.options) {
            val optionToken = option.token!!.toToken<PRODUCT_OPTION>()
            val optionUrlToImageMutable = mutableMapOf<String, InternalImage>()
            val optionCdnImageHashToImageMutable = mutableMapOf<String, InternalImage>()

            populateImageMatchMapsForImages(
                urlToToken = optionUrlToImageMutable,
                cdnImageHashToToken = optionCdnImageHashToImageMutable,
                images = option.internalImages,
            )

            optionLevelUrlToImageByOptionTokenMutable[optionToken] = optionUrlToImageMutable
            optionLevelCdnImageHashToImageByOptionTokenMutable[optionToken] = optionCdnImageHashToImageMutable
        }

        productLevelUrlToImage = productLevelUrlToImageMutable
        productLevelCdnImageHashToImage = productLevelCdnImageHashToImageMutable
        optionLevelUrlToImageByOptionToken = optionLevelUrlToImageByOptionTokenMutable
        optionLevelCdnImageHashToImageByOptionToken = optionLevelCdnImageHashToImageByOptionTokenMutable
    }

    /**
     * Finds a matching Faire image token for a given Shopify image within the specified context.
     * Logic:
     *   1. Check if the posImage.externalUrl matches any Faire image.originalUrl within the context.
     *   2. Check if the posImage.imageHash matches any Faire image hash within the context, extracted from the
     *   CDN url image.url.
     */
    fun findMatchForImage(
        posImageData: PosImageData,
        context: ImageMatchContext,
    ): InternalImage? {
        val (urlToImage, cdnImageHashToImage) = when (context) {
            is ImageMatchContext.Product -> productLevelUrlToImage to productLevelCdnImageHashToImage
            is ImageMatchContext.ProductOption -> {
                val optionUrlToImage = optionLevelUrlToImageByOptionToken[context.optionToken] ?: mapOf()
                val optionCdnImageHashToImage = optionLevelCdnImageHashToImageByOptionToken[context.optionToken] ?: mapOf()
                optionUrlToImage to optionCdnImageHashToImage
            }
        }

        return urlToImage[posImageData.externalUrl] ?: cdnImageHashToImage[posImageData.imageHash]
    }

    private fun populateImageMatchMapsForImages(
        urlToToken: MutableMap<String, InternalImage>,
        cdnImageHashToToken: MutableMap<String, InternalImage>,
        images: List<InternalImage>,
    ) {
        for (faireImage in images) {
            if (faireImage.originalUrl != null) {
                urlToToken[faireImage.originalUrl!!] = faireImage
            }

            if (faireImage.url != null) {
                val imageHash = imageUrlValidator.extractImageHashFromFaireCdnUrl(faireImage.url!!)
                if (imageHash != null) {
                    cdnImageHashToToken[imageHash] = faireImage
                }
            }
        }
    }

    sealed interface ImageMatchContext {
        object Product : ImageMatchContext
        data class ProductOption(val optionToken: Token<PRODUCT_OPTION>) : ImageMatchContext
    }

    interface Factory {
        fun create(product: InternalProduct): ShopifyToFaireImageMatcher
    }

    data class PosImageData(
        val externalUrl: String?,
        val imageHash: String?,
    ) {
        companion object {
            fun fromDbPosImageV2(session: ReadSession, dbPosImage: DbPosImageV2): PosImageData {
                return PosImageData(
                    externalUrl = dbPosImage.externalUrl,
                    imageHash = dbPosImage.imageHash,
                )
            }
        }
    }
}

package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.SecondImageSuggestionEligibilityResolver.Decision
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ImageOrderingModelVersion
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag
import jakarta.inject.Inject
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Applies the image-ordering ("second image") tag to a product image for the SIP experiment.
 *
 * For this first experiment we do not persist a suggestion anywhere: the image tag itself is the record. We only
 * tag images where moving the image to the second PDP slot can actually change the displayed order (see
 * [SecondImageSuggestionEligibilityResolver]). The tag is written through [ImageOrderingTagWriter] so the change
 * is synced back to the monolith.
 */
class SecondImageSuggestionManager @Inject internal constructor(
    private val transactor: Transactor,
    private val imageOrderingTagWriter: ImageOrderingTagWriter,
) {
    fun applyTag(
        productToken: Token<PRODUCT>,
        imageToken: Token<IMAGE>,
        modelVersion: ImageOrderingModelVersion,
    ): Outcome {
        return transactor.callPrimary { session ->
            val tag = ProductListingQualityImageOrderingTag.getImageTag(modelVersion)
            if (ImageQueries.findByToken(session, imageToken).tags.contains(tag)) {
                return@callPrimary Outcome.Applied
            }

            val product = ProductQueries.findByToken(session, productToken)

            val orderedImageTokens = ProductImages.orderImages(
                candidates = product.images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
                ordering = ProductImages.Ordering.PRODUCT_PROTO_IMAGE_LIST,
                imageView = ProductImageViews.dbImageEntity,
            ).map { it.token }
            val hasOptionsWithImages = product.getNonDeletedOptions().any { it.images.isNotEmpty() }
            val heroImageToken = product.getBestImage()?.token

            when (
                SecondImageSuggestionEligibilityResolver.resolve(
                    orderedImageTokens = orderedImageTokens,
                    hasOptionsWithImages = hasOptionsWithImages,
                    selectedImageToken = imageToken,
                    heroImageToken = heroImageToken,
                )
            ) {
                Decision.IMAGE_NOT_ON_PRODUCT -> {
                    logger.warn(
                        message = "Skipping second image suggestion: image does not belong to product",
                        metadata = mapOf(
                            "productToken" to productToken.id,
                            "imageToken" to imageToken.id,
                        ),
                    )
                    Outcome.Skipped("Image $imageToken does not belong to product $productToken")
                }

                Decision.TOO_FEW_IMAGES -> {
                    logger.info(
                        message = "Skipping second image suggestion: product has too few images to reorder",
                        metadata = mapOf(
                            "productToken" to productToken.id,
                            "imageToken" to imageToken.id,
                            "imageCount" to orderedImageTokens.size,
                        ),
                    )
                    Outcome.Skipped("Product $productToken has ${orderedImageTokens.size} images (<= 4); nothing to reorder")
                }

                Decision.ORDER_UNCHANGED -> {
                    logger.info(
                        message = "Skipping second image suggestion: selected image is already shown first or second",
                        metadata = mapOf(
                            "productToken" to productToken.id,
                            "imageToken" to imageToken.id,
                        ),
                    )
                    Outcome.Skipped("Selected image $imageToken is already the hero or first non-hero image")
                }

                Decision.APPLY -> {
                    imageOrderingTagWriter.moveTag(session, product, imageToken, tag)
                    Outcome.Applied
                }
            }
        }
    }

    sealed interface Outcome {
        object Applied : Outcome
        data class Skipped(val reason: String) : Outcome
    }
}

package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionValidator.Decision
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ImageOrderingModelVersion
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Applies the image-ordering tags for a suggested ordering: one image per PDP slot after the hero. A suggestion that
 * fails [ImageOrderingSuggestionValidator] is skipped whole, so the displayed order never mixes two suggestions.
 */
class ImageOrderingSuggestionManager @Inject internal constructor(
    private val transactor: Transactor,
    private val imageOrderingTagWriter: ImageOrderingTagWriter,
) {
    /** @param imageTokensByPosition the suggested image per PDP slot; slot 1 is the hero, so suggestions start at 2. */
    fun applyTags(
        productToken: Token<PRODUCT>,
        imageTokensByPosition: Map<Int, Token<IMAGE>>,
        modelVersion: ImageOrderingModelVersion,
    ): Outcome {
        return transactor.callPrimary { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val suggestedImageTokens = imageTokensByPosition.values.toList()
            val metadata = mapOf(
                "productToken" to productToken.id,
                "imageTokens" to suggestedImageTokens.joinToString { it.id },
                "modelVersion" to modelVersion.name,
            )

            when (
                ImageOrderingSuggestionValidator.validate(
                    productImageTokens = product.images.mapToSet { it.token },
                    suggestedImageTokens = suggestedImageTokens,
                    heroImageToken = product.getBestImage()?.token,
                )
            ) {
                Decision.DUPLICATE_IMAGES -> {
                    logger.warn(
                        message = "Skipping image ordering suggestion: the same image was suggested for two positions",
                        metadata = metadata,
                    )
                    Outcome.Skipped("Suggested images $suggestedImageTokens for product $productToken are not distinct")
                }

                Decision.IMAGE_NOT_ON_PRODUCT -> {
                    logger.warn(
                        message = "Skipping image ordering suggestion: an image does not belong to product",
                        metadata = metadata,
                    )
                    Outcome.Skipped("Suggested images $suggestedImageTokens do not all belong to product $productToken")
                }

                Decision.HERO_IMAGE_SUGGESTED -> {
                    logger.warn(
                        message = "Skipping image ordering suggestion: the hero image was suggested for a later position",
                        metadata = metadata,
                    )
                    Outcome.Skipped("Suggested images $suggestedImageTokens for product $productToken include the hero image")
                }

                Decision.APPLY -> {
                    imageOrderingTagWriter.removeTags(
                        session = session,
                        product = product,
                        tags = ProductListingQualityImageOrderingTag.IMAGE_ORDERING_V2_TAGS,
                    )
                    for ((position, imageToken) in imageTokensByPosition) {
                        imageOrderingTagWriter.moveTag(
                            session = session,
                            product = product,
                            imageToken = imageToken,
                            tag = ProductListingQualityImageOrderingTag.getImageTag(modelVersion, position),
                        )
                    }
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

package com.faire.catalogs.product_listing_quality.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.TokenType.PRODUCT
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionV2DynamoBackedDataProvider
import com.faire.product_listing_quality.suggestion.toDynamoAttributes
import com.faire.product_listing_quality.suggestion.toV2
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.EnrichedImagesRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.MarkdownDescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.product_listing_quality.SeedProductContentSuggestion
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionEnrichedImages
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionHigherResReplacement
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionMarkdownDescription
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionTitle
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsRequest
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DataSeederProductContentSuggestionService @Inject constructor(
    private val v2Suggestions: ProductContentSuggestionV2DynamoBackedDataProvider,
    private val gson: Gson,
) {
    fun seedContentSuggestions(
        request: SeedProductContentSuggestionsRequest,
    ): SeedProductContentSuggestionsResponse {
        if (request.suggestions.isEmpty()) {
            throw badRequest("suggestions must not be empty")
        }

        for (suggestion in request.suggestions) {
            val productContentSuggestion = toProductContentSuggestion(suggestion)
            v2Suggestions.putItem(
                productContentSuggestion.productToken,
                gson.toJson(productContentSuggestion.toV2().toDynamoAttributes()),
            )
        }

        return SeedProductContentSuggestionsResponse(
            seededCount = request.suggestions.size,
        )
    }

    private fun toProductContentSuggestion(
        suggestion: SeedProductContentSuggestion,
    ): ProductContentSuggestion {
        val productTokenString = suggestion.productToken?.takeIf { it.isNotBlank() }
            ?: throw badRequest("productToken is required")
        if (!productTokenString.isValidTokenOf(PRODUCT)) {
            throw badRequest("productToken must be a valid product token")
        }
        if (suggestion.outpaintedReplacement != null) {
            throw badRequest("outpaintedReplacement is no longer supported on product $productTokenString")
        }
        val higherResReplacement = suggestion.higherResReplacement
        val enrichedImages = suggestion.enrichedImages
        val markdownDescription = suggestion.markdownDescription
        val title = suggestion.title
        val pdpSections = suggestion.pdpSections
        if (higherResReplacement == null &&
            enrichedImages == null &&
            markdownDescription == null &&
            title == null &&
            pdpSections == null
        ) {
            throw badRequest(
                "at least one of higherResReplacement, enrichedImages, " +
                    "markdownDescription, title, or pdpSections is required for product $productTokenString",
            )
        }

        return ProductContentSuggestion(
            productToken = productTokenString.toToken(),
            higherResReplacement = higherResReplacement?.let {
                toHigherResReplacementSuggestion(it, productTokenString)
            },
            enrichedImages = enrichedImages?.let { toEnrichedImagesSuggestion(it, productTokenString) },
            markdownDescription = markdownDescription?.let {
                toMarkdownDescriptionSuggestion(it, productTokenString)
            },
            title = title?.let { toTitleSuggestion(it, productTokenString) },
            pdpSections = pdpSections?.let { SeedPdpSectionsSuggestionConverter.toPdpSectionsSuggestion(it) },
        )
    }

    private fun toHigherResReplacementSuggestion(
        higherResReplacement: SeedProductContentSuggestionHigherResReplacement,
        productToken: String,
    ): ProductContentSuggestion.HigherResReplacementSuggestion {
        val originalImageUrl = higherResReplacement.originalImageUrl?.takeIf { it.isNotBlank() }
            ?: throw badRequest("originalImageUrl is required for higherResReplacement on product $productToken")
        val replacementImageUrl = higherResReplacement.replacementImageUrl?.takeIf { it.isNotBlank() }
            ?: throw badRequest("replacementImageUrl is required for higherResReplacement on product $productToken")

        return ProductContentSuggestion.HigherResReplacementSuggestion(
            originalImageUrl = originalImageUrl,
            replacementImageUrl = replacementImageUrl,
            replacementImage = higherResReplacement.replacementImage,
            modelVersion = higherResReplacement.modelVersion
                ?.takeIf { it != HigherResReplacementRecommendation.ModelVersion.MODEL_VERSION_UNKNOWN }
                ?: HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
        )
    }

    private fun toEnrichedImagesSuggestion(
        enrichedImages: SeedProductContentSuggestionEnrichedImages,
        productToken: String,
    ): ProductContentSuggestion.EnrichedImagesSuggestion {
        if (enrichedImages.images.isEmpty()) {
            throw badRequest("images must not be empty for enrichedImages on product $productToken")
        }

        return ProductContentSuggestion.EnrichedImagesSuggestion(
            images = enrichedImages.images,
            modelVersion = enrichedImages.modelVersion
                ?.takeIf { it != EnrichedImagesRecommendation.ModelVersion.MODEL_VERSION_UNKNOWN }
                ?: EnrichedImagesRecommendation.ModelVersion.PIE_V1,
        )
    }

    private fun toMarkdownDescriptionSuggestion(
        markdownDescription: SeedProductContentSuggestionMarkdownDescription,
        productToken: String,
    ): ProductContentSuggestion.ProductMarkdownDescription {
        val markdownText = markdownDescription.markdownText?.takeIf { it.isNotBlank() }
            ?: throw badRequest("markdownText is required for markdownDescription on product $productToken")
        val originalPlaintextDescription = markdownDescription.originalPlaintextDescription?.takeIf { it.isNotBlank() }
            ?: throw badRequest(
                "originalPlaintextDescription is required for markdownDescription on product $productToken",
            )
        val localeKeyProto = markdownDescription.localeKey
            ?: throw badRequest("localeKey is required for markdownDescription on product $productToken")
        if (localeKeyProto.language == null) {
            throw badRequest("localeKey.language is required for markdownDescription on product $productToken")
        }

        return ProductContentSuggestion.ProductMarkdownDescription(
            markdownText = markdownText,
            originalPlaintextDescription = originalPlaintextDescription,
            localeKey = LocaleKey.fromProto(localeKeyProto),
            modelVersion = markdownDescription.modelVersion
                ?.takeIf { it != MarkdownDescriptionRecommendation.ModelVersion.MODEL_VERSION_UNKNOWN }
                ?: MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1,
        )
    }

    private fun toTitleSuggestion(
        title: SeedProductContentSuggestionTitle,
        productToken: String,
    ): ProductContentSuggestion.TitleSuggestion {
        val suggestedTitle = title.suggestedTitle?.takeIf { it.isNotBlank() }
            ?: throw badRequest("suggestedTitle is required for title on product $productToken")
        val modelVersion = title.modelVersion
            ?.takeIf { it != TitleRecommendation.ModelVersion.MODEL_VERSION_UNKNOWN }
            ?: TitleRecommendation.ModelVersion.V4

        return ProductContentSuggestion.TitleSuggestion(
            byModelVersion = mapOf(modelVersion to suggestedTitle),
        )
    }
}

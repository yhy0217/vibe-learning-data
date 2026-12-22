package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.TruncatedProductTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.AppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
class ContainerProductNamesProducer @Inject internal constructor(
    private val productExperimentation: ListingQualityProductExperimentation,
    private val appliedSuggestionRecorder: AppliedSuggestionRecorder,
) : Producer {
    @Produces
    fun produces(
        @TruncatedProductTiles tiles: Map<ContainerKey, List<ProductTileData>>,
        productContentSuggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        surface: Surface? = null,
        requestId: String? = null,
    ): Map<ContainerKey, Map<Token<PRODUCT>, String>> {
        val experiment = productExperimentation.getAllExperiments()
        val decorates = experiment != null && !experiment.hasNoEnabledExperiments()
        val recordingSurface = surface?.takeIf { experiment?.useAppliedSuggestionRecording == true }

        return tiles.mapValues { (_, containerTiles) ->
            containerTiles.mapNotNull { tile ->
                val product = tile.product ?: return@mapNotNull null
                val productToken = product.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val suggestion = productContentSuggestions[productToken]?.takeUnless { it.hasNoSuggestion() }
                val name = if (experiment != null && suggestion != null) {
                    applyTitle(
                        product = product,
                        productToken = productToken,
                        suggestion = suggestion,
                        experiment = experiment,
                        decorates = decorates,
                        recordingSurface = recordingSurface,
                        requestId = requestId,
                    )
                } else {
                    product.name
                }
                name?.let { productToken to it }
            }.toMap()
        }
    }

    private fun applyTitle(
        product: ProductTileData.Product,
        productToken: Token<PRODUCT>,
        suggestion: ProductContentSuggestion,
        experiment: ExperimentationStatus,
        decorates: Boolean,
        recordingSurface: Surface?,
        requestId: String?,
    ): String? {
        val appliedTitle = ProductExperimentationDecorator.applyTitleSuggestionWithResolution(
            currentTitle = product.name,
            suggestion = suggestion,
            experiment = experiment,
        )
        if (recordingSurface != null) {
            appliedSuggestionRecorder.record(
                productToken = productToken,
                surface = recordingSurface,
                experiment = experiment,
                candidates = appliedTitle.resolution.candidates,
                requestId = requestId,
                impressionId = product.impressionId,
            )
        }
        return appliedTitle.value?.takeIf { decorates } ?: product.name
    }
}

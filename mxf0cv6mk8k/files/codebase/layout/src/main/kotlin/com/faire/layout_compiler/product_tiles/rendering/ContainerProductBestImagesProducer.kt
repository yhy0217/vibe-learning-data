package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout.product_tiles.presentation.toProto
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.CroppedBestImages
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.AppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@Dependency(ContainerCroppedBestImagesProducer::class, CroppedBestImages::class)
class ContainerProductBestImagesProducer @Inject internal constructor(
    private val productExperimentation: ListingQualityProductExperimentation,
    private val appliedSuggestionRecorder: AppliedSuggestionRecorder,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        @CroppedBestImages croppedBestImagesByContainer: Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>>,
        applicableSuggestionsByContainer: Map<ContainerKey, Map<Token<PRODUCT>, ApplicableProductContentSuggestion>>,
        portraitByContainer: Map<ContainerKey, Boolean>,
        surface: Surface? = null,
        requestId: String? = null,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>> {
        val experiment = productExperimentation.getAllExperiments()
        val decorates = experiment != null && !experiment.hasNoEnabledExperiments()
        val recordingSurface = surface?.takeIf { experiment?.useAppliedSuggestionRecording == true }

        return containers.mapValues { (containerKey, container) ->
            val usePortrait = portraitByContainer[containerKey] == true
            container.tiles.mapNotNull { tile ->
                val product = tile.product ?: return@mapNotNull null
                val productToken = product.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val applicableSuggestion = applicableSuggestionsByContainer[containerKey]?.get(productToken)
                val croppedImage = croppedBestImagesByContainer[containerKey]?.get(productToken)
                val bestImage = if (experiment != null && applicableSuggestion != null) {
                    applyHero(
                        impressionId = product.impressionId,
                        usePortrait = usePortrait,
                        croppedImage = croppedImage,
                        productToken = productToken,
                        applicableSuggestion = applicableSuggestion,
                        experiment = experiment,
                        decorates = decorates,
                        recordingSurface = recordingSurface,
                        requestId = requestId,
                    )
                } else {
                    croppedImage
                }
                bestImage?.let { productToken to it }
            }.toMap()
        }
    }

    private fun applyHero(
        impressionId: String?,
        usePortrait: Boolean,
        croppedImage: ProductTileData.Image?,
        productToken: Token<PRODUCT>,
        applicableSuggestion: ApplicableProductContentSuggestion,
        experiment: ExperimentationStatus,
        decorates: Boolean,
        recordingSurface: Surface?,
        requestId: String?,
    ): ProductTileData.Image? {
        val currentImage = croppedImage?.toProto()
        val appliedHero = ProductExperimentationDecorator.applyHeroSuggestionWithResolution(
            currentImage = currentImage,
            applicableSuggestion = applicableSuggestion,
            experiment = experiment,
            toVertical = usePortrait,
        )
        if (recordingSurface != null) {
            appliedSuggestionRecorder.record(
                productToken = productToken,
                surface = recordingSurface,
                experiment = experiment,
                candidates = appliedHero.resolution.candidates,
                requestId = requestId,
                impressionId = impressionId,
            )
        }
        return appliedHero.value?.takeIf { decorates }?.toProductTileData() ?: croppedImage
    }
}

package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProto
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductSuggestionModelVersions
import com.faire.product_listing_quality.suggestion.modelVersions
import com.faire.product_listing_quality.suggestion.resolvedModelVersionsForAssignment
import com.faire.product_listing_quality.suggestion.resolverModelVersionsToAssign
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The settings a product tile's view assigns, per container and product. Each kind of setting is resolved by its own
 * private function against what the tile renders in that container, and the names are merged per product.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
class ContainerProductSettingsToAssignOnViewProducer @Inject internal constructor(
    private val listingQualityProductExperimentation: ListingQualityProductExperimentation,
) : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        productContentSuggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        croppedBestImagesByContainer: Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>>,
        applicableSuggestionsByContainer: Map<ContainerKey, Map<Token<PRODUCT>, ApplicableProductContentSuggestion>>,
        portraitByContainer: Map<ContainerKey, Boolean>,
    ): Map<ContainerKey, Map<Token<PRODUCT>, List<String>>> {
        val suggestionsExperiment = if (productContentSuggestions.isEmpty()) {
            null
        } else {
            listingQualityProductExperimentation.getAllExperiments()
        }
        // Title settings depend only on the product's suggestion, not on the container or tile, so a product shown in
        // several containers is resolved once. Hero settings depend on each container's crop and are not cached.
        val titleSettingsByProduct = mutableMapOf<Token<PRODUCT>, List<String>>()

        return containers.mapValues { (containerKey, container) ->
            val usePortrait = portraitByContainer[containerKey] == true
            val applicableSuggestions = applicableSuggestionsByContainer[containerKey].orEmpty()
            val croppedBestImages = croppedBestImagesByContainer[containerKey].orEmpty()
            container.tiles.mapNotNull { tile ->
                val productToken = tile.product?.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val suggestion = productContentSuggestions[productToken]?.takeUnless { it.hasNoSuggestion() }

                val settings = buildList {
                    if (suggestion != null) {
                        if (tile.selectedProductOptionToken == null) {
                            addAll(
                                heroSettings(
                                    productToken = productToken,
                                    currentImage = croppedBestImages[productToken]?.toProto(),
                                    applicableSuggestion = applicableSuggestions[productToken],
                                    suggestionsExperiment = suggestionsExperiment,
                                    usePortrait = usePortrait,
                                ),
                            )
                        }
                        addAll(
                            titleSettingsByProduct.getOrPut(productToken) {
                                titleSettings(suggestion, suggestionsExperiment)
                            },
                        )
                    }
                }.distinct()

                settings.takeIf { it.isNotEmpty() }?.let { productToken to it }
            }.toMap()
        }
    }

    private fun heroSettings(
        productToken: Token<PRODUCT>,
        currentImage: Image?,
        applicableSuggestion: ApplicableProductContentSuggestion?,
        suggestionsExperiment: ExperimentationStatus?,
        usePortrait: Boolean,
    ): List<String> {
        if (applicableSuggestion == null) return listOf()

        val modelVersions = listOf(applicableSuggestion.suggestion).resolverModelVersionsToAssign(
            currentImagesByProductToken = mapOf(productToken to currentImage),
            experiment = suggestionsExperiment,
            toVertical = usePortrait,
            isVerticalInCatNav = false,
        )
        return tileSuggestionSettings(
            ProductSuggestionModelVersions(
                hisModelVersions = modelVersions.hisModelVersions,
                focusModelVersions = modelVersions.focusModelVersions,
                descriptionModelVersions = listOf(),
                higherResReplacementModelVersions = modelVersions.higherResReplacementModelVersions,
            ),
        )
    }

    private fun titleSettings(
        suggestion: ProductContentSuggestion,
        suggestionsExperiment: ExperimentationStatus?,
    ): List<String> {
        val modelVersions = if (suggestionsExperiment == null) {
            listOf(suggestion).modelVersions()
        } else {
            listOf(suggestion).resolvedModelVersionsForAssignment(
                currentImagesByProductToken = mapOf(),
                experiment = suggestionsExperiment,
            )
        }
        return tileSuggestionSettings(
            ProductSuggestionModelVersions(
                hisModelVersions = listOf(),
                focusModelVersions = listOf(),
                descriptionModelVersions = listOf(),
                titleModelVersions = modelVersions.titleModelVersions,
            ),
        )
    }

    private fun tileSuggestionSettings(modelVersions: ProductSuggestionModelVersions): List<String> {
        return listingQualityProductExperimentation.getCurrentExperiments(
            modelVersions = modelVersions,
            suggestionTypes = ContentSuggestionType.Tile,
        ).map { it.name }
    }
}

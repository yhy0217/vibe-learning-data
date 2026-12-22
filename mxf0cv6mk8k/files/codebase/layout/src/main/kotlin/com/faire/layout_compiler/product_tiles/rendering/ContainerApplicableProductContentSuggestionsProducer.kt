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
import com.faire.layout_compiler.product_tiles.rendering.qualifiers.CroppedBestImages
import com.faire.localization.LocaleKey
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The listing-quality suggestion that applies to what each container's tile shows, per container and product.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@Dependency(ContainerCroppedBestImagesProducer::class, CroppedBestImages::class)
class ContainerApplicableProductContentSuggestionsProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        productContentSuggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        @CroppedBestImages croppedBestImagesByContainer: Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>>,
        localeKey: LocaleKey,
        portraitByContainer: Map<ContainerKey, Boolean>,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ApplicableProductContentSuggestion>> {
        return containers.mapValues { (containerKey, container) ->
            val usePortrait = portraitByContainer[containerKey] == true
            val croppedBestImages = croppedBestImagesByContainer[containerKey].orEmpty()
            container.tiles.mapNotNull { tile ->
                val productToken = tile.product?.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                if (tile.selectedProductOptionToken != null) {
                    return@mapNotNull null
                }
                val suggestion = productContentSuggestions[productToken]?.takeUnless { it.hasNoSuggestion() }
                    ?: return@mapNotNull null
                val currentImage = croppedBestImages[productToken]?.toProto()
                val applicableSuggestion = ContainerHeroSuggestionsHelper.applicableSuggestion(
                    suggestion = suggestion,
                    currentImage = currentImage,
                    localeKey = localeKey,
                    usePortrait = usePortrait,
                ) ?: return@mapNotNull null

                productToken to applicableSuggestion
            }.toMap()
        }
    }
}

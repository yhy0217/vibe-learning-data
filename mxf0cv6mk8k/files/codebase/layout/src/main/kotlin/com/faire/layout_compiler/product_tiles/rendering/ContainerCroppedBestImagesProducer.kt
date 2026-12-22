package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.applyOrientationCrop
import com.faire.layout.product_tiles.presentation.applyXpAwarePortraitCrop
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LeanProductTile.ImageOrientation
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * What each container's tile shows as its hero before listing-quality suggestions apply, per container and product.
 * Applying the hero and assigning its settings both start from it, so the setting can't describe an image the tile
 * doesn't show, and the crop is done once.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
class ContainerCroppedBestImagesProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        containers: Map<ContainerKey, ProductTileContainerData>,
        portraitByContainer: Map<ContainerKey, Boolean>,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>> {
        return containers.mapValues { (containerKey, container) ->
            val usePortrait = portraitByContainer[containerKey] == true
            container.tiles.mapNotNull { tile ->
                val productToken = tile.product?.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                val croppedImage = croppedBestImage(tile, usePortrait) ?: return@mapNotNull null
                productToken to croppedImage
            }.toMap()
        }
    }

    /**
     * A default-option image is cropped with the XP-aware crop, like the legacy tile did; the product's own hero is
     * cropped plainly.
     */
    private fun croppedBestImage(tile: ProductTileData, usePortrait: Boolean): ProductTileData.Image? {
        return when {
            !usePortrait -> tile.bestImage
            tile.selectedProductOptionToken != null -> tile.bestImage.applyXpAwarePortraitCrop()
            else -> tile.bestImage.applyOrientationCrop(ImageOrientation.PORTRAIT)
        }
    }
}

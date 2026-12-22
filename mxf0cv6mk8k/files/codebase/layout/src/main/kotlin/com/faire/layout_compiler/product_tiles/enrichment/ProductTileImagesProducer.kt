package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.EnrichmentProductOption
import com.faire.enrichment.products.producers.ProductTileBestImageResolver
import com.faire.enrichment.products.producers.ProductTileOptionsDetailsProducer.ProductTileOptionsDetails
import com.faire.enrichment.products.producers.SwatchAndOptionComputer.ProductSwatchAndOptions
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout_compiler.product_tiles.producers.LayoutProductImages
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The images every container shows for a product. The "best" is the product's primary image, or its default option's
 * image. It is neither cropped nor decorated. The primary image can be modified depending on the container and
 * the request, so modifications like cropping are applied later, during rendering.
 */
internal data class ProductTileImages(
    val images: List<ProductTileData.Image>,
    val bestImage: ProductTileData.Image?,
    val selectedProductOptionToken: String?,
)

@Singleton
@RunOnRequestThread
internal class ProductTileImagesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        layoutProducts: List<LayoutProduct>,
        optionsDetailsByProductToken: Map<Token<PRODUCT>, ProductTileOptionsDetails>,
        swatchesAndOptionsByProduct: Map<Token<PRODUCT>, ProductSwatchAndOptions>,
        optionsByProduct: Map<Token<PRODUCT>, List<EnrichmentProductOption>>,
    ): Map<Token<PRODUCT>, ProductTileImages> {
        return layoutProducts.mapNotNull { layoutProduct ->
            val productToken = layoutProduct.token?.toToken<PRODUCT>() ?: return@mapNotNull null
            val optionsDetails = optionsDetailsByProductToken[productToken]

            val resolvedBestImage = ProductTileBestImageResolver.resolve(
                baselineImage = LayoutProductImages.primaryImage(layoutProduct),
                defaultOptionToken = optionsDetails?.defaultOptionToken,
                swatchesAndOptions = swatchesAndOptionsByProduct[productToken]
                    ?.swatchAndOptions
                    .orEmpty()
                    .takeIf { optionsDetails?.optionsDetails is ProductTileData.OptionsDetails.Swatches }
                    .orEmpty(),
                options = optionsByProduct[productToken].orEmpty(),
            )

            productToken to ProductTileImages(
                images = LayoutProductImages.orderedMediaImages(layoutProduct).map { it.toProductTileData() },
                bestImage = resolvedBestImage.image?.toProductTileData(),
                selectedProductOptionToken = resolvedBestImage.selectedProductOptionToken,
            )
        }.toMap()
    }
}

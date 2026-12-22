package com.faire.layout_compiler.product_tiles.producers

import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private const val NUMBER_OF_IMAGES_TO_RETURN = 5

/** The product and option images shown on a tile, shared by the legacy and the native enrichment graphs. */
internal object LayoutProductImages {
    fun primaryImage(product: LayoutProduct): Image? {
        return ProductImages.selectImage(
            candidates = candidates(product),
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.protoImage,
        )
    }

    /** Product and option images in display order, limited to what a tile can show. */
    fun orderedMediaImages(product: LayoutProduct): List<Image> {
        return ProductImages.orderImages(
            candidates = candidates(product),
            ordering = ProductImages.Ordering.PRODUCT_MEDIA,
            imageView = ProductImageViews.protoImage,
        ).take(NUMBER_OF_IMAGES_TO_RETURN)
    }

    private fun candidates(product: LayoutProduct): List<ProductImages.Candidate<Image>> {
        return product.images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT) +
            product.options.flatMap { option ->
                option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
            }
    }
}

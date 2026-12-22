package com.faire.pdp.producers.suggested_orders

import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.proto.data.Image
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

/**
 * Selects up to two images for a last-order or suggested-order card: option-local images for
 * the ordered options first, then product gallery images as fill.
 *
 * Callers adapt their runtime-specific product type into plain [Image] lists so this shared
 * module never takes a product proto as input.
 */
object LastOrderImageResolver {
    private const val MAX_RECENT_ORDER_IMAGES = 2

    fun resolve(
        orderedOptionImages: List<List<Image>>,
        productImages: List<Image>,
    ): List<Image> {
        val selectedOptionImages = orderedOptionImages.mapNotNull(::selectOptionImage)
        return (selectedOptionImages + orderProductImages(productImages))
            .distinctBy { it.url }
            .take(MAX_RECENT_ORDER_IMAGES)
    }

    private fun selectOptionImage(images: List<Image>): Image? = ProductImages.selectImage(
        candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_OPTION),
        selection = ProductImages.Selection.OPTION_LOCAL,
        imageView = ProductImageViews.protoImage,
    )

    private fun orderProductImages(images: List<Image>): List<Image> = ProductImages.orderImages(
        candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
        ordering = ProductImages.Ordering.HERO_FIRST_INPUT_ORDER,
        imageView = ProductImageViews.protoImage,
    )
}

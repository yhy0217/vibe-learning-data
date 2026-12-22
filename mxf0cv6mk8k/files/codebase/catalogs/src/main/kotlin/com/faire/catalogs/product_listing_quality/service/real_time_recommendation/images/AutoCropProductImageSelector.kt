package com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images

import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.proto.data.Image
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

/** Selects the current product image used as the source for auto-crop recommendations. */
internal object AutoCropProductImageSelector {
    /** Selects only from direct product images; option fallback is intentionally out of scope for auto-crop. */
    fun selectSourceImage(productImages: List<Image>): Image? {
        return ProductImages.selectImage(
            candidates = productImages.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            selection = ProductImages.Selection.PRIMARY_WITHIN_SCOPE,
            imageView = ProductImageViews.protoImage,
        )
    }
}

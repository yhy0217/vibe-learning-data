// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

internal object BackendProductImageSelector {
    /** Selects a product payload image, preferring direct product images before option image fallback. */
    fun selectProductImage(product: Product): Image? {
        return ProductImages.selectImage(
            candidates = productImageCandidates(product),
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.protoImage,
        )
    }

    private fun productImageCandidates(product: Product): List<ProductImages.Candidate<Image>> {
        return product.images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT) +
            product.options.flatMap { option ->
                option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
            }
    }
}

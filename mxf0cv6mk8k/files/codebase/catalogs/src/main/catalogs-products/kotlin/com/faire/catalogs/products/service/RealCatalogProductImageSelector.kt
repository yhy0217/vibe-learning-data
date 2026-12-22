@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.catalogs.products.api.CatalogProductImageSelector
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

internal object RealCatalogProductImageSelector : CatalogProductImageSelector {
    /** Selects a product image, preserving direct product images before option fallback images. */
    override fun selectProductImage(product: Product): Image? {
        val candidates = product.images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT) +
            product.options.flatMap { option ->
                option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
            }

        return ProductImages.selectImage(
            candidates = candidates,
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.protoImage,
        )
    }
}

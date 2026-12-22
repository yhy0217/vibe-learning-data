// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.images.DbImage
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

/** Builds shared product-image candidates for backend product persistence image methods. */
internal fun Iterable<DbImage>.asProductImageCandidates(
    relationship: ProductImages.Relationship,
): List<ProductImages.Candidate<DbImage>> {
    return map { image ->
        ProductImages.Candidate(
            image = image,
            relationship = relationship,
        )
    }
}

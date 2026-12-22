package com.faire.layout.persistence

import com.faire.images.ProductImageOrderingAndSelection as ProductImages

/** Builds shared product-image candidates for layout product persistence image methods. */
internal fun Iterable<DbLayoutImage>.asProductImageCandidates(
    relationship: ProductImages.Relationship,
): List<ProductImages.Candidate<DbLayoutImage>> {
    return map { image ->
        ProductImages.Candidate(
            image = image,
            relationship = relationship,
        )
    }
}

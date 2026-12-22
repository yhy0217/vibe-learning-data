package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

internal fun Iterable<DbCatalogImage>.asProductImageCandidates(
    relationship: ProductImages.Relationship,
): List<ProductImages.Candidate<DbCatalogImage>> {
    return map { image ->
        ProductImages.Candidate(
            image = image,
            relationship = relationship,
        )
    }
}

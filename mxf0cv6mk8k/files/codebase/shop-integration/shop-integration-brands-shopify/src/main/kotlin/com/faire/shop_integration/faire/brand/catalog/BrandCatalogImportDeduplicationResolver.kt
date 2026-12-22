package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.containsAnyOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object BrandCatalogImportDeduplicationResolver {
    data class Result(
        val newPosProductIds: List<Id<DbPosProduct>>,
        val duplicatedPosProductIds: List<Id<DbPosProduct>>,
        val duplicatedProductVariantsCount: Int,
    )

    /**
     * A POS product is a duplicate if ANY of its options already have a non-deleted match - importing only the
     * unmatched remainder of its options is not supported, so the whole product is skipped from this import.
     */
    fun resolve(
        allPosOptionIdsByProductId: Map<Id<DbPosProduct>, List<Id<DbPosProductOption>>>,
        posOptionIdsByProductId: Map<Id<DbPosProduct>, List<Id<DbPosProductOption>>>,
        matchedPosProductOptionIds: Set<Id<DbPosProductOption>>,
    ): Result {
        val (newEntries, duplicatedEntries) = allPosOptionIdsByProductId.entries
            .partition { (_, posProductOptionIds) -> !matchedPosProductOptionIds.containsAnyOf(posProductOptionIds) }

        // Sort isn't strictly necessary but it makes ordering deterministic which prevents test flake
        val newPosProductIds = newEntries.map { it.key }.sorted()
        val duplicatedPosProductIds = duplicatedEntries.map { it.key }

        return Result(
            newPosProductIds = newPosProductIds,
            duplicatedPosProductIds = duplicatedPosProductIds,
            duplicatedProductVariantsCount = duplicatedPosProductIds.sumOf { posOptionIdsByProductId[it]?.size ?: 0 },
        )
    }
}

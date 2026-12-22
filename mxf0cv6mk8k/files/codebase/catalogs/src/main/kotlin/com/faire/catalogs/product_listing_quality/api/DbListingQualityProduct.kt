package com.faire.catalogs.product_listing_quality.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.Cacheable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.proto.data.Product

/**
 * Interface defining the product contract for listing quality operations.
 *
 * This interface is only implemented by `DbCatalogProduct` from the catalogs-products-persistence module.
 * It exists to provide a contract between the `catalogs-products-persistence` and `catalogs-listing-quality` modules,
 * avoiding a circular dependency where `catalogs-listing-quality` would depend directly on `DbCatalogProduct`.
 *
 * By depending on this interface instead of the concrete implementation, `catalogs-listing-quality` can perform
 * listing quality operations on products without creating a circular module dependency.
 *
 * This interface replaces the temporary `DbProduct` interface from `catalogs-migrating-api`.
 */
interface DbListingQualityProduct : DbExposedEntity<PRODUCT>, Cacheable<PRODUCT, Product> {
    val brandToken: Token<BRAND>
    val description: String?
    val images: Set<DbImageEntity>
    val optionsIncludingDeleted: List<DbListingQualityProductOption>

    fun getUntranslatedName(): String
    fun getBestImage(): DbImageEntity?
    fun getNonDeletedOptions(): List<DbListingQualityProductOption>
}

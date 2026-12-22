package com.faire.catalogs.product_listing_quality.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.Cacheable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption

/**
 * Interface defining the product option contract for listing quality operations.
 *
 * This interface is only implemented by `DbCatalogProductOption` from the catalogs-products-persistence module.
 * It exists to provide a contract between the `catalogs-products-persistence` and `catalogs-listing-quality` modules,
 * avoiding a circular dependency where `catalogs-listing-quality` would depend directly on `DbCatalogProductOption`.
 *
 * By depending on this interface instead of the concrete implementation, `catalogs-listing-quality` can perform
 * listing quality operations on product options without creating a circular module dependency.
 */
interface DbListingQualityProductOption : DbExposedEntity<PRODUCT_OPTION>, Cacheable<PRODUCT_OPTION, ProductOption> {
    val productToken: Token<PRODUCT>
    val lifecycleState: Product.LifecycleState
    val images: Set<DbImageEntity>
}

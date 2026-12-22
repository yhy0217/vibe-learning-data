// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/** For performing CRUD operations on DbProductLastUpdateSource */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductLastUpdateSourceManager @Inject constructor(
    private val transactor: Transactor,
    private val dbProductLastUpdateSourceFactory: DbProductLastUpdateSource.Factory,
) {
    fun createOrUpdateForProduct(
        productToken: Token<PRODUCT>,
        updatedByUserToken: Token<USER>?,
        updatedProductVersion: Long,
        updatedWith: Product.CreatedWith,
        productUpdatedAt: DateTime,
    ) {
        transactor.callPrimary { session ->
            val dbProductLastUpdateSource = ProductLastUpdateSourceQueries.findLastUpdateSourceForProduct(
                session = session,
                productToken = productToken,
            )
            if (dbProductLastUpdateSource != null) {
                dbProductLastUpdateSource.update(
                    lastUpdatedBy = updatedByUserToken,
                    lastUpdatedProductVersion = updatedProductVersion,
                    lastUpdatedWith = updatedWith,
                    productLastUpdatedAt = productUpdatedAt,
                )
                return@callPrimary session.update(dbProductLastUpdateSource)
            }
            dbProductLastUpdateSourceFactory.create(
                session = session,
                productToken = productToken,
                updatedBy = updatedByUserToken,
                updatedProductVersion = updatedProductVersion,
                updatedWith = updatedWith,
                productUpdatedAt = productUpdatedAt,
            )
        }
    }
}

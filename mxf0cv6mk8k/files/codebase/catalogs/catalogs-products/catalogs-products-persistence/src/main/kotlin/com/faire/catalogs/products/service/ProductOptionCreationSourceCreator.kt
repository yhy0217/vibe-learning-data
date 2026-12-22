package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSource
import com.faire.catalogs.persistence.queries.ProductOptionCreationSourceQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * This class abstracts the way a product creation source is created across services such that
 * each service needs to implement and bind a ProductCreationSourceManager.
 */
@Singleton
internal class ProductOptionCreationSourceCreator @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val dbProductOptionCreationSourceFactory: DbCatalogProductOptionCreationSource.Factory,
) {
    fun maybeCreateProductOptionCreationSourceIfNotExists(
        productOptionToken: Token<PRODUCT_OPTION>,
        createdAt: DateTime?,
        source: ProductCreationSource,
    ) {
        transactor.callPrimary { session ->
            // It's possible that we're re-processing this event; only create it if it doesn't already exist
            if (ProductOptionCreationSourceQueries.existsByProductOptionToken(session, productOptionToken)) {
                return@callPrimary
            }

            dbProductOptionCreationSourceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                createdAt = createdAt ?: clock.currentDateTime(),
                source = source,
            )
        }
    }
}

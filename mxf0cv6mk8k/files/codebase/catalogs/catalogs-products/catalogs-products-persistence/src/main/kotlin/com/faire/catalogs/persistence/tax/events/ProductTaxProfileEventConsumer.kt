package com.faire.catalogs.persistence.tax.events

import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfile
import com.faire.catalogs.persistence.tax.queries.ProductTaxProfileQueries
import com.faire.core.event.ImmutableReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.tax.ProductTaxProfileEvent
import com.google.common.hash.HashCode
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

/**
 * This consumer ignores duplicate events for the same product tax profile since the entity is immutable in monolith.
 * If in the future, this entity becomes mutable, we can switch to use the ReplicatedEntityEventConsumer directly.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
class ProductTaxProfileEventConsumer @Inject constructor() : ImmutableReplicatedEntityEventConsumer<
    DbCatalogProductTaxProfile,
    ProductTaxProfileEvent,
    >(logger) {

    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductTaxProfileEvent,
    ): DbCatalogProductTaxProfile? {
        return ProductTaxProfileQueries.singleByReducedRateHashOrNull(
            session = session,
            reducedRateHash = HashCode.fromString(event.reducedRatesSha256Hash).asBytes(),
        )
    }
}

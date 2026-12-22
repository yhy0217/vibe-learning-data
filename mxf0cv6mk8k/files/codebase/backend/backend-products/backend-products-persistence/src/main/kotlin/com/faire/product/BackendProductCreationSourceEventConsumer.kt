// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductCreationSourceEvent
import com.faire.core.event.ImmutableReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

/**
 * Consumes product creation sources from catalogs in the cases where catalogs is the source of truth for these.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class BackendProductCreationSourceEventConsumer @Inject constructor() :
    ImmutableReplicatedEntityEventConsumer<DbProductCreationSource, ProductCreationSourceEvent>(logger) {

    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductCreationSourceEvent,
    ): DbProductCreationSource? {
        return ProductCreationSourceQueries.singleOrNullByProductToken(
            session = session,
            productToken = event.productToken,
        )
    }

    override fun wouldChangeState(
        session: ReadSession,
        dbEntity: DbProductCreationSource,
        event: ProductCreationSourceEvent,
    ): Boolean {
        val stateFromDb = dbEntity.toProto()
        val stateFromEvent = ProductCreationSource(
            createdBy = event.createdBy,
            createdByUserToken = event.createdByUserToken,
            createdWith = event.createdWith,
            createdWithApiPartnerToken = event.createdWithApiPartnerToken,
        )
        return stateFromDb != stateFromEvent
    }
}

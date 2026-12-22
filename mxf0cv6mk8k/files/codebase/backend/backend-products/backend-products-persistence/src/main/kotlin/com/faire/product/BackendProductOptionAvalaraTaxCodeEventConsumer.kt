// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.tax.ProductOptionAvalaraTaxCodeEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.taxes.ProductTaxCodeCacheInvalidator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BackendProductOptionAvalaraTaxCodeEventConsumer @Inject constructor(
    private val productTaxCodeCacheInvalidator: ProductTaxCodeCacheInvalidator,
) :
    ReplicatedEntityEventConsumer<DbBackendProductOptionAvalaraTaxCode, ProductOptionAvalaraTaxCodeEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductOptionAvalaraTaxCodeEvent,
    ): DbBackendProductOptionAvalaraTaxCode? {
        return BackendProductOptionAvalaraTaxCodeQueries.singleOrNullByProductOptionToken(
            session = session,
            productOptionToken = event.productOptionToken,
        )
    }

    override fun syncDbEntities(
        session: WriteSession,
        dbEntity: DbBackendProductOptionAvalaraTaxCode,
        event: ProductOptionAvalaraTaxCodeEvent,
        isUpdate: Boolean,
    ) {
        super.syncDbEntities(session, dbEntity, event, isUpdate)
        val productOptionToken = event.productOptionToken
        session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            productTaxCodeCacheInvalidator.invalidateProductOptions(setOf(productOptionToken))
        }
    }
}

// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.tax.ProductOptionTaxProfileEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BackendProductOptionTaxProfileEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbBackendProductOptionTaxProfile, ProductOptionTaxProfileEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductOptionTaxProfileEvent,
    ): DbBackendProductOptionTaxProfile? {
        return ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
            session = session,
            productOptionToken = event.productOptionToken,
        )
    }
}

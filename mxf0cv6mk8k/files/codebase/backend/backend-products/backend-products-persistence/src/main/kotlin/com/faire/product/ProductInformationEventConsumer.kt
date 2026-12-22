// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductInformationEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product.ProductInformationQueries.ProductInformationKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class ProductInformationEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbProductInformation, ProductInformationEvent, ProductInformationKey>() {
    override fun toEntityKey(event: ProductInformationEvent): ProductInformationKey {
        return ProductInformationKey(event.productToken, event.fieldName)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ProductInformationKey>,
    ): Map<ProductInformationKey, DbProductInformation> {
        return ProductInformationQueries.getEntitiesByKeys(session, entityKeys.toSet())
    }
}

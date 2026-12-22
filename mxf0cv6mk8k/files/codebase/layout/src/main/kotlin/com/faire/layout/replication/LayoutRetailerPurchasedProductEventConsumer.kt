package com.faire.layout.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerPurchasedProduct
import com.faire.layout.persistence.DbRetailerPurchasedProduct.RetailerPurchasedProductId
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.orders.RetailerPurchasedProductEventConsumer
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutRetailerPurchasedProductEventConsumer @Inject constructor() :
    RetailerPurchasedProductEventConsumer<RetailerPurchasedProductId, DbRetailerPurchasedProduct>() {
    override fun getKeyForEvent(event: OrderItemEvent): RetailerPurchasedProductId {
        return RetailerPurchasedProductId(event.retailerToken!!, event.productToken)
    }

    override fun getExistingEntities(
        session: ReadSession,
        keys: Set<RetailerPurchasedProductId>,
    ): Map<RetailerPurchasedProductId, DbRetailerPurchasedProduct> {
        return session.createYawnCriteria(DbRetailerPurchasedProductTable) { addIn(it.cid, keys) }.list().associateBy { it.cid }
    }

    override fun createEntity(session: WriteSession, event: OrderItemEvent): DbRetailerPurchasedProduct = DbRetailerPurchasedProduct(event)
}

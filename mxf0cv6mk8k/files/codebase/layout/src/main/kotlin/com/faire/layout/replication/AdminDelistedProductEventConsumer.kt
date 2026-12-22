package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.AdminDelistedProductQueries
import com.faire.layout.persistence.DbAdminDelistedProduct
import com.faire.persistence.ReadSession
import com.faire.products.AdminDelistedProductEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class AdminDelistedProductEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbAdminDelistedProduct, AdminDelistedProductEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: AdminDelistedProductEvent,
    ): DbAdminDelistedProduct? {
        return AdminDelistedProductQueries.singleOrNullByProductTokenAndDelistedAt(
            session = session,
            productToken = event.productToken,
            delistedAt = event.delistedAt,
        )
    }
}

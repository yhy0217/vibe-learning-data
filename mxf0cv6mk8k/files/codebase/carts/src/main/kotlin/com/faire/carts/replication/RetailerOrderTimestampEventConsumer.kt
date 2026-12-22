package com.faire.carts.replication

import com.faire.carts.persistence.DbRetailerOrderTimestamp
import com.faire.carts.persistence.RetailerOrderTimestampQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART_CHECKOUT_IMPROVEMENT
import com.faire.persistence.ReadSession
import com.faire.retailers.RetailerOrderTimestampEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(CART_CHECKOUT_IMPROVEMENT)
internal class RetailerOrderTimestampEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbRetailerOrderTimestamp, RetailerOrderTimestampEvent>() {
    override fun getEntityOrNull(session: ReadSession, event: RetailerOrderTimestampEvent): DbRetailerOrderTimestamp? {
        return RetailerOrderTimestampQueries.singleOrNullByRetailerToken(session, event.retailerToken)
    }
}

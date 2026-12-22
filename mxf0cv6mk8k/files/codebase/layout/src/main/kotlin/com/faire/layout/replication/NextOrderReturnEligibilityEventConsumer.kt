package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbNextOrderReturnEligibility
import com.faire.layout.persistence.NextOrderReturnEligibilityQueries
import com.faire.orders.events.NextOrderReturnEligibility
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class NextOrderReturnEligibilityEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbNextOrderReturnEligibility, NextOrderReturnEligibility>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: NextOrderReturnEligibility,
    ): DbNextOrderReturnEligibility? {
        return NextOrderReturnEligibilityQueries.singleOrNullByRetailerAndBrand(
            session,
            retailerToken = event.retailerToken,
            brandToken = event.brandToken,
        )
    }
}

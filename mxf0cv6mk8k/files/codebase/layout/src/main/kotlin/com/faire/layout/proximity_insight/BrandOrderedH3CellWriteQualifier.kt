package com.faire.layout.proximity_insight

import com.faire.layout.persistence.BrandOrderProximityInsightRow
import com.faire.proto.data.BrandOrder

internal object BrandOrderedH3CellWriteQualifier {
    private val BRAND_ACCEPTED_STATES = setOf(
        BrandOrder.State.BACKORDERED,
        BrandOrder.State.DELIVERED,
        BrandOrder.State.PROCESSING,
        BrandOrder.State.SHIPPED,
        BrandOrder.State.SHIPPED_WAITING_ON_CARRIER_DATA,
    )

    fun qualifies(
        state: BrandOrder.State,
        isElevateOrder: Boolean,
        isSampleOrder: Boolean,
    ): Boolean {
        return state in BRAND_ACCEPTED_STATES && !isElevateOrder && !isSampleOrder
    }
}

internal fun BrandOrderProximityInsightRow.qualifiesForBrandMap(): Boolean {
    return BrandOrderedH3CellWriteQualifier.qualifies(
        state = state,
        isElevateOrder = isElevateOrder,
        isSampleOrder = isSampleOrder,
    )
}

package com.faire.catalogs.bulk_products.service

import com.faire.product.StopSellingAtCalculator
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import org.joda.time.DateTime
import org.joda.time.Days

internal object ProductOptionOrderabilityApplier {
    fun applyOrderability(
        productOption: ProductOption,
        preorderable: Boolean?,
        shipByStartDate: DateTime?,
        shipByEndDate: DateTime?,
        orderByDate: DateTime?,
        keepActivePastOrderByDate: Boolean?,
    ): ProductOption {
        val canCalculateShipWindowDays = shipByStartDate != null && shipByEndDate != null
        val expectedShipWindowDays = if (canCalculateShipWindowDays) {
            Days.daysBetween(shipByStartDate, shipByEndDate).days.toLong()
        } else {
            null
        }

        return productOption.copy(
            orderabilityType = if (preorderable == true) PREORDER else IMMEDIATE,
            expectedShipDate = shipByStartDate?.millis,
            expectedShipWindowDays = expectedShipWindowDays,
            stopSellingAt = StopSellingAtCalculator.calculateStopSellingAt(
                preorderable = preorderable,
                keepActivePastOrderByDate = keepActivePastOrderByDate,
                expectedShipDate = shipByStartDate,
                orderByDate = orderByDate,
            )?.millis,
        )
    }
}

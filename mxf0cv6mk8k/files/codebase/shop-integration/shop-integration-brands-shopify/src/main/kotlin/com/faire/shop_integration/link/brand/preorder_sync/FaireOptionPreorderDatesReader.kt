package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.FaireOptionPreorderDates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal object FaireOptionPreorderDatesReader {
    /** Null unless [option] is a preorder on Faire; catalogs stores its dates as epoch millis on UTC days. */
    fun read(option: InternalProductOption): FaireOptionPreorderDates? {
        if (option.orderabilityType != OrderabilityType.PREORDER) {
            return null
        }
        val shipWindowStart = option.expectedShipDate?.toUtcDate()
        return FaireOptionPreorderDates(
            shipWindow = shipWindowStart?.let { start ->
                DateInterval(start = start, end = start.plusDays(option.expectedShipWindowDays ?: 0L))
            },
            orderDeadline = option.stopSellingAt?.toUtcDate(),
        )
    }

    private fun Long.toUtcDate(): LocalDate = LocalDate.ofInstant(Instant.ofEpochMilli(this), ZoneOffset.UTC)
}

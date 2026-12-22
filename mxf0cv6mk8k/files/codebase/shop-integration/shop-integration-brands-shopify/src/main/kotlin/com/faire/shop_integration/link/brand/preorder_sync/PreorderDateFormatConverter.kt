package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.preorder.PreorderDates
import java.time.LocalDate
import java.time.ZoneOffset

internal object PreorderDateFormatConverter {
    /**
     * The epoch millis catalogs stores for a preorder ship date or order deadline: [date] at a fixed UTC time of day.
     */
    fun toEpochMillis(date: LocalDate): Long {
        return date.atTime(PreorderDates.TIME_OF_DAY).toInstant(ZoneOffset.UTC).toEpochMilli()
    }
}

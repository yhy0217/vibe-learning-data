package com.faire.carts

import com.faire.common.DateTimeRange
import com.faire.common.DateTimes
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator

internal object ShipmentGroupTextFormatter {
    fun formatEstimatedGetByDateRange(
        range: DateTimeRange,
        useSimplifiedFormatting: Boolean,
        dateFormatter: DateFormatter,
        stringTranslator: StringTranslator,
    ): String {
        val formattedDate = dateFormatter.formatDateRangeWithoutYear(range.startDate, range.endDate)
        val stringKey = if (useSimplifiedFormatting) {
            "cart.est_delivery.short.mobile"
        } else {
            "cart.est_delivery"
        }
        return stringTranslator.get(stringKey, formattedDate)
    }

    fun formatTitle(
        groupName: String?,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
        requestedShipDate: Long?,
        isFaireSourceLeadTime: Boolean,
        useSimplifiedFormatting: Boolean,
        dateFormatter: DateFormatter,
        stringTranslator: StringTranslator,
    ): String? {
        if (!useSimplifiedFormatting || isFaireSourceLeadTime) {
            return groupName
        }

        val shipDateMillis = when {
            expectedShipWindowDays == null && requestedShipDate != null -> requestedShipDate
            expectedShipDate != null -> expectedShipDate
            else -> null
        }

        return if (shipDateMillis != null) {
            val formattedDate = dateFormatter.format(
                date = DateTimes.fromMillis(shipDateMillis),
                format = FaireDateFormat.SHORT_DATE,
            )
            stringTranslator.get("cart.ships", formattedDate)
        } else {
            groupName
        }
    }
}

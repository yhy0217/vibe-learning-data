package com.faire.catalogs.bulk_products.service

import com.faire.common.DateTimes
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

internal object ProductOrderabilityValidDateTime {
    fun isValidTimestamp(dateTime: DateTime?): Boolean {
        return if (dateTime != null) {
            DateTime(dateTime, DateTimeZone.UTC) in minDateTime()..maxDateTime()
        } else {
            true
        }
    }

    private fun maxDateTime(): DateTime {
        return DateTimes.MAX_MYSQL_TIMESTAMP
            .withDayOfYear(1)
            .withTimeAtStartOfDay()
    }

    private fun minDateTime(): DateTime {
        return DateTime(1970, 1, 1, 0, 0, 0, 0, DateTimeZone.UTC)
    }
}

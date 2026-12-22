package com.faire.catalogs.products.preorder

import com.faire.common.DateTimes
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

internal object PacificDayBoundaries {
    val NOV_18: DateTime = DateTime(2026, 11, 18, 0, 0, DateTimeZone.UTC)
    val NOV_17_11_30_PM_PACIFIC: DateTime = DateTime(2026, 11, 17, 23, 30, DateTimes.PACIFIC_TIMEZONE)
    val NOV_18_12_30_AM_PACIFIC: DateTime = DateTime(2026, 11, 18, 0, 30, DateTimes.PACIFIC_TIMEZONE)
    val NOV_18_11_30_PM_PACIFIC: DateTime = DateTime(2026, 11, 18, 23, 30, DateTimes.PACIFIC_TIMEZONE)
    val NOV_19_12_30_AM_PACIFIC: DateTime = DateTime(2026, 11, 19, 0, 30, DateTimes.PACIFIC_TIMEZONE)
}

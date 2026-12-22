package com.faire.layout.samples

import com.faire.core.time.Clock
import org.joda.time.DateTime

internal object MonthlySampleRequestCounter {
    fun countCreatedThisMonth(createdAts: Collection<DateTime?>, clock: Clock): Long {
        val startOfMonth = clock.currentDateTime().withDayOfMonth(1).withTime(0, 0, 0, 0)
        return createdAts.count { createdAt -> createdAt != null && !createdAt.isBefore(startOfMonth) }.toLong()
    }
}

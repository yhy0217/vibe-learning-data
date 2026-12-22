package com.faire.catalogs.product_change_history.service.persistence

import org.joda.time.DateTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Converts timestamps to the UTC [LocalDateTime] values SQLDelight binds for TIMESTAMP columns such as
 * `changed_at`, so SQLDelight writes and filters line up with what Hibernate stores in the same columns.
 */
internal object ProductChangeHistoryTimestampConverter {
    fun toColumnValue(dateTime: DateTime): LocalDateTime {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(dateTime.millis), ZoneOffset.UTC)
    }
}

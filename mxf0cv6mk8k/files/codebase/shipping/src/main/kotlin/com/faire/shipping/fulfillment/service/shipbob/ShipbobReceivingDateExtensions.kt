package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.toDateTime
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.joda.time.LocalTime
import java.time.Instant
import java.util.Date

private val NOON = LocalTime(12, 0)
private val UNSET_DATE_THRESHOLD_MILLIS = DateTime(9999, 1, 1, 0, 0, DateTimeZone.UTC).millis

internal fun Date.toUtcDateTime(): DateTime = time.toDateTime()

internal fun Date.toUtcLocalDate(): LocalDate = toUtcDateTime().toLocalDate()

internal fun LocalDate.toNoonUtcInstant(): Instant = Instant.ofEpochMilli(toDateTime(NOON, DateTimeZone.UTC).millis)

/**
 * ShipBob types `expected_arrival_date` as a non-nullable .NET `DateTime` and sends
 * `DateTime.MaxValue` when no date was supplied, so an absent date arrives as year 9999 rather than
 * null. Gson truncates the fractional seconds, so this is a threshold rather than an equality check.
 */
internal fun Date.toUtcLocalDateOrNullIfUnset(): LocalDate? =
    takeIf { it.time < UNSET_DATE_THRESHOLD_MILLIS }?.toUtcLocalDate()

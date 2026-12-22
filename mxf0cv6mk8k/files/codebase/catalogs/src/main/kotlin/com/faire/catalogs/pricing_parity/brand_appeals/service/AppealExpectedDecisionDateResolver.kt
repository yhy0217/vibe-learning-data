package com.faire.catalogs.pricing_parity.brand_appeals.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime
import org.joda.time.DateTimeConstants
import org.joda.time.DateTimeZone

private const val EXPECTED_DECISION_BUSINESS_DAYS = 3

private val WEEKEND_DAYS = setOf(DateTimeConstants.SATURDAY, DateTimeConstants.SUNDAY)

/**
 * The date by which Ops is expected to decide a pricing appeal: three business days after submission, at the
 * submission's time of day. Weekends are skipped in UTC, the zone the pricing parity enforcement day boundaries use,
 * so the result does not depend on the zone [submittedAt] carries. Holidays are not skipped.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object AppealExpectedDecisionDateResolver {
    fun expectedDecisionAt(submittedAt: DateTime): DateTime {
        return generateSequence(submittedAt.withZone(DateTimeZone.UTC).plusDays(1)) { it.plusDays(1) }
            .filter { it.dayOfWeek !in WEEKEND_DAYS }
            .elementAt(EXPECTED_DECISION_BUSINESS_DAYS - 1)
    }
}

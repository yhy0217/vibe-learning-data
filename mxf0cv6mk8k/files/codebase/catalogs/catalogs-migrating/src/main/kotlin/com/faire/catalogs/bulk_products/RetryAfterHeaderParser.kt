package com.faire.catalogs.bulk_products

import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val WHOLE_SECONDS_REGEX = Regex("""\d+""")

/** Longer waits all tell the same story, and the cap keeps a value of any length from overflowing. */
private val MAX_WAIT_SECONDS = Duration.ofDays(365).seconds

/**
 * Reads the `Retry-After` header of a bulk image download's 429 or 503 response for [RetryAfterRecorder]. The header
 * comes from arbitrary hosts, so any value yields a result and parsing never throws.
 */
@Singleton
class RetryAfterHeaderParser @Inject internal constructor(private val clock: Clock) {
    /**
     * An HTTP date is measured from [clock]'s now, and one already past asks for no wait. Anything that is neither whole
     * seconds nor an RFC 1123 date, including a negative number or a blank value, is [ParsedRetryAfter.Form.UNPARSEABLE].
     */
    fun parse(header: String?): ParsedRetryAfter {
        val value = header?.trim() ?: return ParsedRetryAfter.ABSENT
        if (WHOLE_SECONDS_REGEX.matches(value)) {
            return ParsedRetryAfter.withWait(ParsedRetryAfter.Form.SECONDS, value.toLongOrNull() ?: Long.MAX_VALUE)
        }
        val retryAt = try {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        } catch (_: DateTimeParseException) {
            return ParsedRetryAfter.UNPARSEABLE
        }
        return ParsedRetryAfter.withWait(ParsedRetryAfter.Form.DATE, Duration.between(clock.currentInstant(), retryAt).seconds)
    }
}

/** [seconds] and [waitBucket] are null exactly when the header gave no wait: it was absent or unparseable. */
data class ParsedRetryAfter(val form: Form, val seconds: Long?, val waitBucket: WaitBucket?) {
    enum class Form {
        ABSENT,
        SECONDS,
        DATE,
        UNPARSEABLE,
    }

    /** Fine enough to chart the distribution of requested waits while keeping the metric tag to a few values. */
    enum class WaitBucket(val maxSeconds: Long) {
        ZERO(0),
        UP_TO_1_SECOND(1),
        UP_TO_5_SECONDS(5),
        UP_TO_10_SECONDS(10),
        UP_TO_30_SECONDS(30),
        UP_TO_60_SECONDS(60),
        UP_TO_5_MINUTES(300),
        OVER_5_MINUTES(Long.MAX_VALUE),
    }

    companion object {
        val ABSENT = ParsedRetryAfter(form = Form.ABSENT, seconds = null, waitBucket = null)
        val UNPARSEABLE = ParsedRetryAfter(form = Form.UNPARSEABLE, seconds = null, waitBucket = null)

        internal fun withWait(form: Form, seconds: Long): ParsedRetryAfter {
            return ParsedRetryAfter(form, seconds.coerceIn(0, MAX_WAIT_SECONDS), WaitBucket.entries.first { seconds <= it.maxSeconds })
        }
    }
}

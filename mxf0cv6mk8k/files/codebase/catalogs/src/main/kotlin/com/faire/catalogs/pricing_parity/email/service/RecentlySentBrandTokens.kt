package com.faire.catalogs.pricing_parity.email.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import org.joda.time.DateTime

/**
 * [MsrpEmailSendTrackingService.findBrandTokensSentBetween] with exclusive-since semantics (`sentAt >
 * sinceExclusive`), for callers whose window is naturally phrased that way (e.g. "sent within the last N months").
 * `findBrandTokensSentBetween`'s own `startInclusive` is inclusive of the boundary instant, so nudging the start
 * forward by one millisecond converts "at or after" into "strictly after".
 */
internal fun MsrpEmailSendTrackingService.findBrandTokensSentSince(
    brandTokens: Set<Token<BRAND>>,
    emailType: MsrpEmailType,
    sinceExclusive: DateTime,
    endExclusive: DateTime,
): Set<Token<BRAND>> = findBrandTokensSentBetween(
    brandTokens = brandTokens,
    emailType = emailType,
    startInclusive = sinceExclusive.plusMillis(1),
    endExclusive = endExclusive,
)

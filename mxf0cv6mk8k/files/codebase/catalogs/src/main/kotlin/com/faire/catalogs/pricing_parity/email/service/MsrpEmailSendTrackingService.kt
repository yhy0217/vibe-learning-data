package com.faire.catalogs.pricing_parity.email.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

internal interface MsrpEmailSendTrackingService {
    fun stampSend(brandToken: Token<BRAND>, emailType: MsrpEmailType, sentAt: DateTime)

    fun getLastSentAt(brandToken: Token<BRAND>, emailType: MsrpEmailType): DateTime?

    /** Brands that have never been sent [emailType] are absent from the returned map. */
    fun getLastSentAtByBrand(
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
    ): Map<Token<BRAND>, DateTime>

    /**
     * Brands sent [emailType] at least once within the window, which unlike [getLastSentAtByBrand] considers every
     * recorded send rather than only the most recent one, so a brand emailed again later is still matched on its
     * earlier send.
     */
    fun findBrandTokensSentBetween(
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
        startInclusive: DateTime,
        endExclusive: DateTime,
    ): Set<Token<BRAND>>

    /**
     * Fetches [emailTypes]' send history for [brandTokens] in a single DynamoDB round-trip per batch of brands,
     * rather than one round-trip per email type. Brands with no send recorded for any of [emailTypes] are absent
     * from the returned map.
     */
    fun getSentInfoByBrand(
        brandTokens: Set<Token<BRAND>>,
        emailTypes: Set<MsrpEmailType>,
    ): Map<Token<BRAND>, EmailSentInfo>
}

/** A brand's send history across whichever [MsrpEmailType]s it was fetched for, keyed by type. */
internal data class EmailSentInfo(private val sentMillisByType: Map<MsrpEmailType, List<Long>>) {
    fun getLastSentAt(emailType: MsrpEmailType): DateTime? {
        val mostRecentMillis = sentMillisByType[emailType]?.maxOrNull() ?: return null
        return DateTime(mostRecentMillis, DateTimeZone.UTC)
    }

    fun getSentAts(emailType: MsrpEmailType): List<DateTime> =
        sentMillisByType[emailType].orEmpty().map { DateTime(it, DateTimeZone.UTC) }
}

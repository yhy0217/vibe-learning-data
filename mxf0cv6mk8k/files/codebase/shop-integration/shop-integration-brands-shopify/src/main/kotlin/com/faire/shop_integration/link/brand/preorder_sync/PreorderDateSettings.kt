package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.shop_integration.link.brand.DbBrandLink

/**
 * The parts of a brand's preorder sync settings that decide a preorder option's dates.
 *
 * @param brandPreorderKeywords the keywords of every selected signal source; the date resolver counts them as ship
 *   date keywords.
 * @param orderDeadlineRule [PreorderOrderDeadlineRule.NO_DEADLINE] when the settings don't specify a deadline.
 */
internal data class PreorderDateSettings(
    val brandPreorderKeywords: PreorderKeywords,
    val missingShipWindowFallback: PreorderMissingShipWindowFallback,
    val orderDeadlineRule: PreorderOrderDeadlineRule,
) {
    companion object {
        fun read(session: ReadSession, brandLinkId: Id<DbBrandLink>): PreorderDateSettings? {
            val dbPreorderSyncSetting = BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, brandLinkId)
                ?: return null
            return PreorderDateSettings(
                brandPreorderKeywords = PreorderSignalSourceKeywordsLoader.load(session, dbPreorderSyncSetting.id)
                    .values
                    .fold(PreorderKeywords.of(listOf()), PreorderKeywords::plus),
                missingShipWindowFallback = PreorderMissingShipWindowFallback.from(
                    missingShipWindowHandling = dbPreorderSyncSetting.missingShipWindowHandling,
                    defaultShipWindowStartDaysAfterBecomingPreorder =
                    dbPreorderSyncSetting.defaultShipWindowStartDaysAfterBecomingPreorder,
                    defaultShipWindowEndDaysAfterStart = dbPreorderSyncSetting.defaultShipWindowEndDaysAfterStart,
                    orderDeadline = dbPreorderSyncSetting.orderDeadline,
                    orderDeadlineDaysBeforeShipWindow = dbPreorderSyncSetting.orderDeadlineDaysBeforeShipWindow,
                ),
                orderDeadlineRule = PreorderOrderDeadlineRule.from(
                    orderDeadline = dbPreorderSyncSetting.orderDeadline,
                    orderDeadlineDaysBeforeShipWindow = dbPreorderSyncSetting.orderDeadlineDaysBeforeShipWindow,
                ) ?: PreorderOrderDeadlineRule.NO_DEADLINE,
            )
        }
    }
}

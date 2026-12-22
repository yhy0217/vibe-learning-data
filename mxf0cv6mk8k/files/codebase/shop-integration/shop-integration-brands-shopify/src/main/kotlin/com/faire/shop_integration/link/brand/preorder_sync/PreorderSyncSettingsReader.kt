package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

@Singleton
internal class PreorderSyncSettingsReader @Inject constructor(
    private val settings: Settings,
) {
    fun read(session: ReadSession, dbBrandLink: DbBrandLink): PreorderSyncSettings? {
        if (!settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117)) {
            return null
        }
        val dbPreorderSyncSetting =
            BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, dbBrandLink.id) ?: return null
        val dbSignalSources = BrandLinkPreorderSignalSourceQueries.findBySettingId(session, dbPreorderSyncSetting.id)
        val dbKeywordsBySourceId = BrandLinkPreorderKeywordQueries
            .findBySignalSourceIds(session, dbSignalSources.map { dbSignalSource -> dbSignalSource.id })
            .groupBy { dbKeyword -> dbKeyword.preorderSignalSource.id }
        return PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.valueOf(
                dbPreorderSyncSetting.preorderProductSyncMode.name,
            ),
            preorderSignalSources = dbSignalSources.map { dbSignalSource ->
                PreorderSignalSourceProto(
                    source = PreorderSignalSourceProto.Source.valueOf(dbSignalSource.source.name),
                    preorderKeywords = dbKeywordsBySourceId[dbSignalSource.id].orEmpty()
                        .map { dbKeyword -> dbKeyword.keyword },
                )
            },
            missingShipWindowHandling = dbPreorderSyncSetting.missingShipWindowHandling?.let { handling ->
                PreorderSyncSettings.MissingShipWindowHandling.valueOf(handling.name)
            },
            defaultShipWindowStartDaysAfterBecomingPreorder =
            dbPreorderSyncSetting.defaultShipWindowStartDaysAfterBecomingPreorder,
            defaultShipWindowEndDaysAfterStart = dbPreorderSyncSetting.defaultShipWindowEndDaysAfterStart,
            orderDeadline = dbPreorderSyncSetting.orderDeadline?.let { orderDeadline ->
                PreorderSyncSettings.OrderDeadline.valueOf(orderDeadline.name)
            },
            orderDeadlineDaysBeforeShipWindow = dbPreorderSyncSetting.orderDeadlineDaysBeforeShipWindow,
            unsupportedPreorderSourceFeedback = dbPreorderSyncSetting.unsupportedPreorderSourceFeedback,
            sellingPlanMatchHandling = dbPreorderSyncSetting.sellingPlanMatchHandling?.let { handling ->
                PreorderSyncSettings.SellingPlanMatchHandling.valueOf(handling.name)
            },
        )
    }
}

package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Decides whether preorder sync runs for a brand: [ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117] is on for it and
 * it saved preorder sync settings with mode [PreorderProductSyncMode.SYNC_AS_PREORDER]. In any other mode its signal
 * sources are not valid.
 */
@Singleton
internal class EnabledPreorderSyncSettingFinder @Inject constructor(
    private val settings: Settings,
) {
    /** The brand's saved preorder sync setting, or null when preorder sync does not run for it. */
    fun findEnabledSetting(session: ReadSession, dbBrandLink: DbBrandLink): DbBrandLinkPreorderSyncSetting? {
        return BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, dbBrandLink.id)
            ?.takeIf { dbPreorderSyncSetting ->
                settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117) &&
                    dbPreorderSyncSetting.preorderProductSyncMode == PreorderProductSyncMode.SYNC_AS_PREORDER
            }
    }
}

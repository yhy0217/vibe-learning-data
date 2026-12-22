package com.faire.shop_integration.link.brand

import com.faire.persistence.ReadSession
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncSettingsReader
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandLinkSettingsResponseBuilder @Inject constructor(
    private val gson: Gson,
    private val fulfillmentSyncPreferenceExposureHelper: FulfillmentSyncPreferenceExposureHelper,
    private val preorderSyncSettingsReader: PreorderSyncSettingsReader,
) {
    fun build(session: ReadSession, dbBrandLink: DbBrandLink): RetailerPosBrandLinkSettings {
        val brandSettings = dbBrandLink.getRetailerPosBrandLinkSettings(session, gson)
            .copy(preorderSyncSettings = preorderSyncSettingsReader.read(session, dbBrandLink))
        return fulfillmentSyncPreferenceExposureHelper.maskWhenDisabled(dbBrandLink.faire_brand.token, brandSettings)
    }
}

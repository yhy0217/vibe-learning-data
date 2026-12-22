package com.faire.carts

import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CheckoutBrandCartSortPolicy @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    fun sortKeys(): List<BrandCartsSortBy> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val isSaveForLaterEnabled = retailerSessionData?.let {
            settings.get(it, ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203)
        } ?: false

        return buildList {
            if (isSaveForLaterEnabled) add(BrandCartsSortBy.STATE)
            add(BrandCartsSortBy.LAST_ITEM_ADDED_AT)
        }
    }
}

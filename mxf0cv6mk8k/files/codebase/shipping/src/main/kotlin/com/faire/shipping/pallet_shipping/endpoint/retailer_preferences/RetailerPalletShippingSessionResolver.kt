package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerPalletShippingSessionResolver @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    fun enabledRetailerToken(): Token<RETAILER> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: throw unauthorized()
        if (!settings.get(retailerSessionData, CoreShipmentSetting.ENABLE_PALLET_SHIPPING_SOYO_RETAILER_260921)) {
            throw notFound()
        }
        return retailerSessionData.retailerToken
    }
}

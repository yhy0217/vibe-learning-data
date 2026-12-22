package com.faire.brands.restrictions

import com.faire.address.LegacyStateOrProvince
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.geoip.GeoIpProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class CartsBrandRestrictions @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    geoIpProvider: GeoIpProvider,
    actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    userSessionLocationProvider: ActionScoped<UserSessionLocation>,
) : BrandRestrictions(geoIpProvider, actionScopedRequestInformation, userSessionLocationProvider) {
    override fun isOnlineOnlyInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.retailer.onlineOnly || currentSessionInfo.retailer.socialSeller
            else -> false
        }
    }

    override fun isSocialSellerInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.retailer.socialSeller
            else -> false
        }
    }

    override fun isBusinessUseBuyerInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.retailer.isReseller == false
            else -> false
        }
    }

    override fun isConfirmedFaireEmployeeRetailerInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo ->
                currentSessionInfo.retailer.identityConfirmed == true &&
                    currentSessionInfo.retailer.isFaireEmployeeRetailer()
            else -> false
        }
    }

    override fun bestRestrictionStateOrProvinceForRetailerInSession(): LegacyStateOrProvince? {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.retailer.stateOrProvince
            else -> null
        }
    }
}

package com.faire.brand.promos

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.geoip.GeoIpProvider
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.LayoutBrandSessionCountryResolver
import com.faire.layout.sessions.RetailerSessionInfo
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class LayoutBrandRestrictions @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val brandSessionCountryResolver: LayoutBrandSessionCountryResolver,
    geoIpProvider: GeoIpProvider,
    actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    userSessionLocationProvider: ActionScoped<UserSessionLocation>,
) : BrandRestrictions(
    geoIpProvider,
    actionScopedRequestInformation,
    userSessionLocationProvider,
) {
    override fun isOnlineOnlyInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.isOnlineOnly || currentSessionInfo.isSocialSeller
            else -> false
        }
    }

    override fun isSocialSellerInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.isSocialSeller
            else -> false
        }
    }

    override fun isBusinessUseBuyerInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.isReseller == false
            else -> false
        }
    }

    override fun isConfirmedFaireEmployeeRetailerInSession(): Boolean {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo ->
                currentSessionInfo.identityConfirmed && currentSessionInfo.isFaireEmployeeRetailer
            else -> false
        }
    }

    override fun bestRestrictionStateOrProvinceForRetailerInSession(): LegacyStateOrProvince? {
        return when (val currentSessionInfo = currentSessionInfoProvider.getIfInScope()) {
            is RetailerSessionInfo -> currentSessionInfo.bestAddressState
            else -> null
        }
    }

    override fun bestRestrictionCountryInSession(): Country? {
        return brandSessionCountryResolver.resolveCountryForBrandSession() ?: super.bestRestrictionCountryInSession()
    }
}

package com.faire.carts.localization

import com.faire.address.Country
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.CurrencyLocaleKeyProvider
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class CartsCurrencyLocaleKeyProvider @Inject constructor(
    @CurrentUser localeKeyProvider: ActionScoped<LocaleKey>,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : CurrencyLocaleKeyProvider(
    localeKeyProvider,
    userSessionLocationProvider,
    requestInformationProvider,
) {
    override fun getUserCountry(): Country? {
        return (currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo)?.retailer?.country
    }
}

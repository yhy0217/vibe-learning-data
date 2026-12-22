package com.faire.layout.localization

import com.faire.address.Country
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.CurrencyLocaleKeyProvider
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.layout.retailers.country
import com.faire.localization.LocaleKey
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class LayoutCurrencyLocaleKeyProvider @Inject constructor(
    @CurrentUser private val actionScopedLocaleKey: ActionScoped<LocaleKey>,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
    userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : CurrencyLocaleKeyProvider(
    actionScopedLocaleKey,
    userSessionLocationProvider,
    requestInformationProvider,
) {
    override fun getUserCountry(): Country? = layoutRetailerProvider.getIfInScope()?.country()
}

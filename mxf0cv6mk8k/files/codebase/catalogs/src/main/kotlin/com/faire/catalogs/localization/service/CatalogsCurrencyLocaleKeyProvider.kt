@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.localization.service

import com.faire.address.Country
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.CurrencyLocaleKeyProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class CatalogsCurrencyLocaleKeyProvider @Inject constructor(
    @CurrentUser actionScopedLocaleKey: ActionScoped<LocaleKey>,
    userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val currentUserEntityProvider: ActionScopedOptional<CurrentUserEntity>,
    private val transactor: Transactor,
) : CurrencyLocaleKeyProvider(
    actionScopedLocaleKey,
    userSessionLocationProvider,
    requestInformationProvider,
) {
    override fun getUserCountry(): Country? {
        return when (val currentUserEntity = currentUserEntityProvider.getOrThrow()) {
            CurrentUserEntity.NoEntity -> null
            is CurrentUserEntity.Brand -> getCountryForBrand(currentUserEntity.token)
            is CurrentUserEntity.EditAsBrand -> getCountryForBrand(currentUserEntity.brandToken)
            // We primarily serve brands and cannot resolve a country for other callers here. Returning null lets
            // the base provider fall back to the session location / locale instead of failing the request with a 500.
            is CurrentUserEntity.Retailer,
            is CurrentUserEntity.User,
            -> null
        }
    }

    private fun getCountryForBrand(brandToken: Token<BRAND>): Country? {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            // This logic matches BackendCurrencyLocaleKeyProvider.getCountryForBrand.
            dbBrand.basedIn ?: dbBrand.inferredShipsFrom
        }
    }
}

package com.faire.carts.validators

import com.faire.address.Country
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsCurrencyLocaleKeyLoader @Inject constructor() : CurrencyLocaleKeyLoader {
    override fun getCurrencyLocaleKey(retailerCountry: Country?, localeKey: LocaleKey?): CurrencyLocaleKey {
        val country = localeKey?.country ?: retailerCountry
        return if (localeKey == null || country == null) {
            CurrencyLocaleKey.USA_ENGLISH
        } else {
            CurrencyLocaleKey(country, localeKey.language)
        }
    }
}

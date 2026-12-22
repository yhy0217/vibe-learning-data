package com.faire.carts.validators

import com.faire.address.Country
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey

internal interface CurrencyLocaleKeyLoader {
    fun getCurrencyLocaleKey(retailerCountry: Country?, localeKey: LocaleKey?): CurrencyLocaleKey
}

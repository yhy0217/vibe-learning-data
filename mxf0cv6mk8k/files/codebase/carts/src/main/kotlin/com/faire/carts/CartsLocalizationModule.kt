package com.faire.carts

import com.faire.carts.validators.CartsCurrencyLocaleKeyLoader
import com.faire.carts.validators.CurrencyLocaleKeyLoader
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.localization.persistence.CachingLocalizationDynamoModule
import com.faire.core.misk.inject.KAbstractModule

internal object CartsLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(LocalizableStringReadModule)
        install(CachingLocalizationDynamoModule)
        bind<CurrencyLocaleKeyLoader>().to<CartsCurrencyLocaleKeyLoader>()
    }
}

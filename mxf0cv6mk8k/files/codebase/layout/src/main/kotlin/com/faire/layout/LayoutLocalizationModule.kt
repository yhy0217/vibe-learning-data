package com.faire.layout

import com.faire.core.inject.typeLiteral
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.localization.RealDateFormatter
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.localization.persistence.CachingLocalizationDynamoModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUser
import com.faire.layout.localization.LayoutCurrencyLocaleKeyProvider
import com.faire.layout.localization.LayoutDynamoLocalizationSettingsModule
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.DateFormatter
import misk.scope.ActionScopedProviderModule

internal object LayoutLocalizationModule : KAbstractModule() {
    override fun configure() {
        bind<DateFormatter>().to<RealDateFormatter>()
        bind<DateFormatter.Factory>().to<RealDateFormatter.Factory>()
        install(StringTranslatorModule)
        install(LocalizableStringReadModule)
        install(CachingLocalizationDynamoModule)
        install(LayoutDynamoLocalizationSettingsModule)

        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    typeLiteral<CurrencyLocaleKey>(),
                    LayoutCurrencyLocaleKeyProvider::class,
                    CurrentUser::class.java,
                )
            }
        })
    }
}

package com.faire.product.translation

import com.faire.common.TokenType
import com.faire.core.inject.typeLiteral
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DynamoLocalizationIndexStores
import com.faire.localization.LocalizationKeyIndexStore
import com.google.inject.multibindings.MapBinder

internal object BackendProductLocalizationKeyIndexModule : KAbstractModule() {
    override fun configure() {
        MapBinder.newMapBinder(
            binder(),
            typeLiteral<TokenType>(),
            typeLiteral<LocalizationKeyIndexStore<*>>(),
            DynamoLocalizationIndexStores::class.java,
        )
            .addBinding(TokenType.PRODUCT)
            .to<BackendProductLocalizationKeyIndexStore>()
    }
}

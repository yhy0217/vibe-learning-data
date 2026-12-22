package com.faire.carts.sessions

import com.faire.carts.localization.CartsCurrencyLocaleKeyProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.session.CurrentUser
import com.faire.localization.CurrencyLocaleKey
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import org.joda.money.CurrencyUnit
import java.util.Optional

object CartsSessionsModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        bindProvider(
            type = object : TypeLiteral<Optional<CurrentSessionInfo>>() {},
            providerType = CurrentSessionInfoProvider::class,
        )

        bindProvider(
            typeLiteral<CurrencyLocaleKey>(),
            CartsCurrencyLocaleKeyProvider::class,
            CurrentUser::class.java,
        )

        bindProvider(
            type = TypeLiteral.get(CurrencyUnit::class.java),
            providerType = CurrentSessionCurrencyProvider::class,
        )
    }
}

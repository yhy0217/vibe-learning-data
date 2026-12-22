package com.faire.layout.sessions

import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import org.joda.money.CurrencyUnit
import java.util.Optional

object LayoutSessionsModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        bindProvider(
            type = object : TypeLiteral<Optional<CurrentSessionInfo>>() {},
            providerType = CurrentSessionInfoProvider::class,
        )

        bindProvider(
            type = TypeLiteral.get(CurrencyUnit::class.java),
            providerType = CurrentSessionCurrencyProvider::class,
        )

        bindProvider(
            type = TypeLiteral.get(PreorderableProductUtilsUser::class.java),
            providerType = ActionScopedPreorderableProductUtilsUserProvider::class,
        )
    }
}

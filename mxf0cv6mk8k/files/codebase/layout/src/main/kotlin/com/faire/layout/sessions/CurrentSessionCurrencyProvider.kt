package com.faire.layout.sessions

import com.faire.core.session.CoreUserSessionCurrencyProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider
import org.joda.money.CurrencyUnit

@Singleton
internal class CurrentSessionCurrencyProvider @Inject constructor(
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
) : ActionScopedProvider<CurrencyUnit> {
    override fun get(): CurrencyUnit {
        return userSessionCurrencyProvider.get()
    }
}

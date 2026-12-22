package com.faire.layout

import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import misk.scope.ActionScopedProvider
import misk.scope.ActionScopedProviderModule
import java.util.Optional

object TestActionScopedLayoutRetailerModule : KAbstractModule() {
    override fun configure() {
        install(TestActionScopedCurrencyLocaleKeyModule())
        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    object : TypeLiteral<Optional<RetailerTokenDataContainer>>() {},
                    ActionScopedRetailerTokenDataProvider::class,
                )
                bindProvider(
                    object : TypeLiteral<Optional<RetailerToken>>() {},
                    ActionScopedRetailerTokenProvider::class,
                )
                bindConstant(LocaleKey::class, LocaleKey.ENGLISH, CurrentUser())
            }
        })
    }
}

private class ActionScopedRetailerTokenProvider @Inject constructor(
    private val actionScopedRetailerDataContainer: ActionScopedOptional<RetailerTokenDataContainer>,
) : ActionScopedProvider<Optional<RetailerToken>> {
    override fun get(): Optional<RetailerToken> {
        val retailerToken = actionScopedRetailerDataContainer.getIfInScope()
            ?.retailerToken
            ?.let { RetailerToken(it) }
        return Optional.ofNullable(retailerToken)
    }
}

private class ActionScopedRetailerTokenDataProvider @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
) : ActionScopedProvider<Optional<RetailerTokenDataContainer>> {
    override fun get(): Optional<RetailerTokenDataContainer> {
        val session = sessionDataProvider.get()
        val retailerTokenDataContainer = if (session == null) {
            RetailerTokenDataContainer(retailerToken = null)
        } else {
            RetailerTokenDataContainer(retailerToken = session.retailerToken)
        }
        return Optional.of(retailerTokenDataContainer)
    }
}

data class RetailerTokenDataContainer(var retailerToken: Token<RETAILER>?)

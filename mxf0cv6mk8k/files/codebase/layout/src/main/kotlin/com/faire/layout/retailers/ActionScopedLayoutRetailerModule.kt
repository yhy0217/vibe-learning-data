package com.faire.layout.retailers

import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUserEntityProviderModule
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.localization.CurrentUserEntity
import com.faire.proto.layout.LayoutRetailer
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import misk.scope.ActionScopedProvider
import misk.scope.ActionScopedProviderModule
import java.util.Optional

object ActionScopedLayoutRetailerModule : KAbstractModule() {
    override fun configure() {
        install(CurrentUserEntityProviderModule)
        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindProvider(
                        object : TypeLiteral<Optional<RetailerTokenDataContainer>>() {},
                        ActionScopedRetailerTokenDataProvider::class,
                    )
                    bindProvider(
                        object : TypeLiteral<Optional<LayoutRetailer>>() {},
                        ActionScopedLayoutRetailerProvider::class,
                    )
                    bindProvider(
                        object : TypeLiteral<Optional<RetailerToken>>() {},
                        ActionScopedRetailerTokenProvider::class,
                    )
                }
            },
        )
    }
}

private class ActionScopedLayoutRetailerProvider @Inject constructor(
    private val actionScopedRetailerDataContainer: ActionScopedOptional<RetailerTokenDataContainer>,
    private val wireCache: WireCache,
) : ActionScopedProvider<Optional<LayoutRetailer>> {
    override fun get(): Optional<LayoutRetailer> {
        val layoutRetailer = actionScopedRetailerDataContainer.getIfInScope()
            ?.retailerToken
            ?.let { wireCache.getRetailer(it) }
        return Optional.ofNullable(layoutRetailer)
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

// Reads the retailer token from the action-scoped CurrentUserEntity. CurrentUserEntityActionScopedProvider
// in turn looks at the seeded @CurrentUser Optional<CurrentUserEntity> (populated by RetailerMqJob when
// running jobs outside of a user session) and falls back to SessionData. This lets retailer-scoped code
// run both under a user session (web requests) and under a seeded entity scope (background jobs).
private class ActionScopedRetailerTokenDataProvider @Inject constructor(
    private val currentUserEntityProvider: ActionScopedOptional<CurrentUserEntity>,
) : ActionScopedProvider<Optional<RetailerTokenDataContainer>> {
    override fun get(): Optional<RetailerTokenDataContainer> {
        val retailerToken = when (val entity = currentUserEntityProvider.getIfInScope()) {
            is CurrentUserEntity.Retailer -> entity.token
            else -> null
        }
        return Optional.of(RetailerTokenDataContainer(retailerToken = retailerToken))
    }
}

data class RetailerTokenDataContainer(var retailerToken: Token<RETAILER>?)

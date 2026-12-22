package com.faire.carts.v2

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.core.session.SessionDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider

@Singleton
internal class ActionScopedCartRetailerProvider @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val cartRetailerLoader: CartRetailerLoader,
) : ActionScopedProvider<CartRetailer> {
    override fun get(): CartRetailer {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: throw unauthorized("Not in a retailer session")
        return cartRetailerLoader.loadCartRetailer(retailerToken)
    }
}

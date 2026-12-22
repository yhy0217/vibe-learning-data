package com.faire.carts.sessions

import com.faire.carts.persistence.DbRetailerTable
import com.faire.carts.v2.CartRetailer
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProvider
import java.util.Optional

@Singleton
internal class CurrentSessionInfoProvider @Inject constructor(
    private val transactor: Transactor,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val sessionDataProvider: SessionDataProvider,
) : ActionScopedProvider<Optional<CurrentSessionInfo>> {
    override fun get(): Optional<CurrentSessionInfo> {
        return Optional.of(
            RetailerSessionInfo(
                retailer = actionScopedCartRetailer.get(),
            ),
        )
    }

    fun getPreorderableProductUtilsUser(cartRetailer: CartRetailer?): PreorderableProductUtilsUser {
        val sessionData = sessionDataProvider.getOrThrow()

        return transactor.callPrimaryReadOnly { session ->
            val isIdentityConfirmedRetailer = cartRetailer?.identityConfirmed
                ?: sessionData.retailerToken?.let { retailerToken ->
                    session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                        addEq(retailers.token, retailerToken)
                        project(retailers.identityConfirmed)
                    }.uniqueResult()
                } ?: false

            PreorderableProductUtilsUser(
                isAdmin = sessionData.isAdmin,
                isEmployee = sessionData.isEmployee,
                isIdentityConfirmedRetailer = isIdentityConfirmedRetailer,
                emailAddress = null, // sending null since we'll retrieve it in `currentSessionCanViewPreorderableProducts`
                brandToken = sessionData.brandToken,
                retailerToken = sessionData.retailerToken,
                userToken = sessionData.userToken,
            )
        }
    }
}

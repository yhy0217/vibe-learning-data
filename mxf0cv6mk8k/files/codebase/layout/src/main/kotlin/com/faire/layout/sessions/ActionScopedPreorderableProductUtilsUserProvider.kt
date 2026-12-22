package com.faire.layout.sessions

import com.faire.common.RetailerToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.persistence.Transactor
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider

@Singleton
internal class ActionScopedPreorderableProductUtilsUserProvider @Inject constructor(
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
    private val wireCache: WireCache,
) : ActionScopedProvider<PreorderableProductUtilsUser> {
    override fun get(): PreorderableProductUtilsUser {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        val retailer = retailerToken?.let { wireCache.getRetailer(it) }
        val sessionData = sessionDataProvider.get()
        val userEmailAddress = sessionData?.userToken?.let { userToken ->
            transactor.callReplicaReadOnly { session ->
                LayoutUserQueries.findEmailAddressByUserToken(session, userToken)
            }
        }

        return PreorderableProductUtilsUser(
            isAdmin = sessionData?.isAdmin ?: false,
            isEmployee = sessionData?.isEmployee ?: false,
            isIdentityConfirmedRetailer = retailer?.identityConfirmed ?: false,
            emailAddress = userEmailAddress?.emailAddress ?: retailer?.emailAddress,
            brandToken = sessionData?.brandToken,
            retailerToken = retailerToken,
        )
    }
}

package com.faire.brands

import com.faire.brand.promos.BasePromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.PromotionalEventFilterCriteria
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsPromotionalEventFilterCriteriaProvider @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : BasePromotionalEventFilterCriteriaProvider() {
    override fun get(): PromotionalEventFilterCriteria? {
        val sessionInfo = try {
            currentSessionInfoProvider.getIfInScope()
        } catch (e: Throwable) {
            return null
        }

        val retailer = (sessionInfo as? RetailerSessionInfo)?.retailer ?: return null
        return PromotionalEventFilterCriteria(
            includeInsiderDayPromosIfApplicable = retailer.hasActiveInsiderMembership(),
        )
    }
}

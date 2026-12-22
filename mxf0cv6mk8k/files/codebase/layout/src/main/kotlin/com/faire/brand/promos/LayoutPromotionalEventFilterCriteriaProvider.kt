package com.faire.brand.promos

import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.retailers.hasActiveInsiderMembership
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPromotionalEventFilterCriteriaProvider @Inject constructor(
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) : BasePromotionalEventFilterCriteriaProvider() {
    override fun get(): PromotionalEventFilterCriteria? {
        val layoutRetailer = layoutRetailerProvider.getIfInScope() ?: return null

        return PromotionalEventFilterCriteria(
            includeInsiderDayPromosIfApplicable = layoutRetailer.hasActiveInsiderMembership(),
        )
    }
}

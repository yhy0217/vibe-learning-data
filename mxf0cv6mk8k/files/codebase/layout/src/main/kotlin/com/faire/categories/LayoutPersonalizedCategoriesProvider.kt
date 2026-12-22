package com.faire.categories

import com.faire.category.BasePersonalizedCategoriesProvider
import com.faire.category.PersonalizedCategoriesProvider
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.hasActiveInsiderMembership
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPersonalizedCategoriesProvider @Inject constructor(
    private val wireCache: WireCache,
) : BasePersonalizedCategoriesProvider() {
    override fun getRetailer(
        retailerToken: Token<RETAILER>,
    ): PersonalizedCategoriesProvider.PersonalizedCategoriesRetailer? {
        val retailer = wireCache.getRetailer(retailerToken) ?: return null

        val hasActiveMembership = retailer.hasActiveInsiderMembership()
        return PersonalizedCategoriesProvider.PersonalizedCategoriesRetailer(
            hasActiveMembership = hasActiveMembership,
        )
    }
}

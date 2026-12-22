package com.faire.recommendations

import com.faire.category.ApparelPreorderableCategoryUtils
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import jakarta.inject.Inject

internal class LayoutPreorderableCategoryUtils @Inject constructor(
    private val wireCache: WireCache,
) : ApparelPreorderableCategoryUtils() {

    override fun isPreorderPageEnabled(retailerToken: Token<RETAILER>): Boolean {
        return wireCache.getRetailer(retailerToken)?.identityConfirmed == true
    }
}

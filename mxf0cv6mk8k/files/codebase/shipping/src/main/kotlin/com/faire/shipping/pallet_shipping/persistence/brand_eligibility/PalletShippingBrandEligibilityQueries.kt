package com.faire.shipping.pallet_shipping.persistence.brand_eligibility

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PALLET_SHIPPING_BRAND_ELIGIBILITY
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object PalletShippingBrandEligibilityQueries :
    EntityWithTokenQueries<DbPalletShippingBrandEligibility, PALLET_SHIPPING_BRAND_ELIGIBILITY>(
        DbPalletShippingBrandEligibility::class.java,
    ) {

    fun singleOrNullByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbPalletShippingBrandEligibility? {
        return session.createYawnCriteria(DbPalletShippingBrandEligibilityTable) { brandEligibilities ->
            addEq(brandEligibilities.brandToken, brandToken)
        }.uniqueResult()
    }

    fun findByBrandTokens(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): List<DbPalletShippingBrandEligibility> {
        if (brandTokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbPalletShippingBrandEligibilityTable) { brandEligibilities ->
            addIn(brandEligibilities.brandToken, brandTokens.toSet())
        }.list()
    }
}

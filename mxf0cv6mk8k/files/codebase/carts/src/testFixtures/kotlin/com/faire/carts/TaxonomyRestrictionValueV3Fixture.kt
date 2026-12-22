package com.faire.carts

import com.faire.address.Country
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.restricted_products.RestrictedProductType
import com.faire.restricted_products.TaxonomyRestrictionValueV3

internal object TaxonomyRestrictionValueV3Fixture {
    fun create(
        feeAmount: FaireMoney = moneyOf(5_00L, "USD"),
        restrictedProductType: RestrictedProductType = RestrictedProductType.FOOD,
        exemptedCountries: Set<Country> = setOf(Country.USA),
        isBlocked: Boolean = false,
        restrictedCountries: Set<Country> = setOf(Country.CAN),
    ): TaxonomyRestrictionValueV3 {
        return TaxonomyRestrictionValueV3(
            feeAmount = feeAmount,
            restrictedProductType = restrictedProductType,
            exemptedCountries = exemptedCountries,
            isBlocked = isBlocked,
            restrictedCountries = restrictedCountries,
        )
    }
}

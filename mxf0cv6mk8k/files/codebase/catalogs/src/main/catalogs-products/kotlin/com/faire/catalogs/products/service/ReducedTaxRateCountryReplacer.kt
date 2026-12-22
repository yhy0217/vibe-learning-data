@file:TagProductArea(ProductArea.TAXES)

package com.faire.catalogs.products.service

import com.faire.common.ReducedTaxRate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

internal object ReducedTaxRateCountryReplacer {
    fun replaceCountryRate(
        existingRates: List<ReducedTaxRate>,
        oldRate: ReducedTaxRate,
        newRate: ReducedTaxRate,
    ): List<ReducedTaxRate> {
        require(oldRate.country == newRate.country) {
            "Old reduced rate $oldRate is not for the same country as $newRate"
        }
        if (oldRate !in existingRates) {
            return existingRates
        }
        return existingRates.map { rate -> if (rate == oldRate) newRate else rate }
    }
}

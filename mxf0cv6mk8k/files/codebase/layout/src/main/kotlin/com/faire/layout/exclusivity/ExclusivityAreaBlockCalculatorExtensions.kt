package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.exclusivity.metrics.ExclusivityAreaBlockUnresolvedMetric

internal fun ExclusivityAreaBlockCalculator.getBlockedBrandsOrRecordUnresolved(
    retailerToken: Token<RETAILER>,
): BlockedBrands? {
    val blockedBrands = getBlockedBrandsForRetailer(retailerToken)
    if (blockedBrands == null) {
        ExclusivityAreaBlockUnresolvedMetric.increment()
    }
    return blockedBrands
}

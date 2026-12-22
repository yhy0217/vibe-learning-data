package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER

interface BrandPageNextOrderReturnEligibilityChecker {
    /**
     * Whether the retailer currently has next-order return eligibility with the brand.
     *
     * Semantics to reproduce (`ReturnEligibilityService.hasNextOrderEligibility`): true only when a
     * next-order return eligibility record exists for this retailer and brand AND its state is ACTIVE. A missing
     * record, or a record in any other state (for example already claimed), is false.
     */
    fun hasNextOrderEligibility(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean
}

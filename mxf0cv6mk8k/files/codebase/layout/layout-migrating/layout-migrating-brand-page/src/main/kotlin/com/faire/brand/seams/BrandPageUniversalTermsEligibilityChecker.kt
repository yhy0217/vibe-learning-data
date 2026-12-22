package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER

interface BrandPageUniversalTermsEligibilityChecker {
    /**
     * Whether the retailer's first order with the brand qualifies for universal terms.
     */
    fun isUniversalTermsFirstOrderEligible(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean
}

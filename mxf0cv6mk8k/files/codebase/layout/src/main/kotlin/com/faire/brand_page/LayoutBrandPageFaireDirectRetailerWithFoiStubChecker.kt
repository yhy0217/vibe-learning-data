package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.retailers.signup_incentive_overlap.FaireDirectRetailerWithFoiChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Always false until the offer replica carries `brandToken` and `source`: no retailer counts as a Faire Direct retailer
 * with a first-order incentive, so the faire-funded promos are never suppressed for that overlap.
 */
@Singleton
internal class LayoutBrandPageFaireDirectRetailerWithFoiStubChecker @Inject constructor() :
    FaireDirectRetailerWithFoiChecker {
    override fun isFaireDirectRetailerWithFOI(retailerToken: Token<RETAILER>): Boolean {
        return false
    }

    override fun isFaireDirectRetailerWithFOI(
        retailerToken: Token<RETAILER>,
        hasFaireDirectRelationshipOnSignup: Boolean,
    ): Boolean {
        return false
    }
}

package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.retailers.apparel.ApparelRetailerDefinition
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutApparelRetailerChecker @Inject constructor(
    private val apparelRetailerDefinition: ApparelRetailerDefinition,
) : ApparelRetailerChecker {
    override fun isApparelRetailer(retailerToken: Token<RETAILER>): Boolean {
        return apparelRetailerDefinition.isApparelRetailer(retailerToken)
    }
}

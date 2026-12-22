package com.faire.retailers.insider

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides a retailer to be used to a location for Insider free shipping calculation.
 */
@Singleton
class CartInsiderRetailerFetcherDataLoader @Inject constructor() : CoreInsiderRetailerFetcherService.DataLoader {
    override fun getRetailerTokenByPostalCodePart(postalCodePart: String, country: Country): Token<RETAILER>? {
        TODO("Not yet implemented")
    }

    override fun getRetailerTokenByCity(city: String, stateOrProvince: StateOrProvince): Token<RETAILER>? {
        TODO("Not yet implemented")
    }

    override fun getRetailerTokenByState(stateOrProvince: StateOrProvince): Token<RETAILER>? {
        TODO("Not yet implemented")
    }
}

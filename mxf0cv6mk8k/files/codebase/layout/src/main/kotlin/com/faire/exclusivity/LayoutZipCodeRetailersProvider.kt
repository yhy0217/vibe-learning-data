package com.faire.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.retailers.ZipCodeRetailersProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutZipCodeRetailersProvider @Inject constructor() : ZipCodeRetailersProvider {
    override fun getRetailerTokensByZipCodePrefix(
        session: ReadSession,
        zipCodePrefix: String,
    ): Set<Token<TokenType.RETAILER>> {
        return RetailerQueries.getRetailerTokensByBestAddressPostalCodePrefix(
            session = session,
            postalCode = zipCodePrefix,
        )
    }
}

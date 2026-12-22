package com.faire.layout.brand_consolidation

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.RetailerVendorUploadMatchQueries
import com.faire.persistence.Transactor
import com.faire.retailers.brand_consolidation.RetailerConsolidationBrandCountCoreService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerConsolidationBrandCountDataLoader @Inject constructor(
    private val transactor: Transactor,
) : RetailerConsolidationBrandCountCoreService.DataLoader {
    override fun getVendorUploadBrandTokens(retailerToken: Token<RETAILER>): List<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            RetailerVendorUploadMatchQueries.findBrandTokensByRetailerToken(session, retailerToken)
        }
    }
}

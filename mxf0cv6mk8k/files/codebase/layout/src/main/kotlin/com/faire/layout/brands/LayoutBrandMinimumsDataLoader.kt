package com.faire.layout.brands

import com.faire.brand.BrandMinimums
import com.faire.brand.crm.BrandCustomerSourceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.BrandCustomerQueries
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandMinimumsDataLoader @Inject constructor(
    private val transactor: Transactor,
) : BrandMinimums.DataLoader {
    override fun loadBrandsWhoUploadedRetailerAsAccount(retailerToken: Token<RETAILER>): List<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            val ownerToken = RetailerQueries.getOwnerUserToken(session, retailerToken)
                ?: return@callPrimaryReadOnly listOf()
            val ownerEmail = LayoutUserQueries.findEmailAddressByUserToken(session, ownerToken)
                ?: return@callPrimaryReadOnly listOf()

            BrandCustomerQueries.findAccountBrandTokensByEmailAddressAndSources(
                session = session,
                emailAddress = ownerEmail.emailAddress,
                sources = BrandCustomerSourceInfo.explicitlyUploadedByBrandSources,
            )
        }
    }
}

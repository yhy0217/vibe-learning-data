package com.faire.brands

import com.faire.brand.BrandMinimums
import com.faire.brand.crm.BrandCustomerSourceInfo
import com.faire.carts.persistence.DbBrandCustomerTable
import com.faire.carts.persistence.DbRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.getByToken
import com.faire.proto.data.BrandCustomer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandMinimumsDataLoader @Inject constructor(
    private val transactor: Transactor,
) : BrandMinimums.DataLoader {
    override fun loadBrandsWhoUploadedRetailerAsAccount(retailerToken: Token<RETAILER>): List<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = session.getByToken<DbRetailer, RETAILER>(retailerToken)
                ?: return@callReplicaReadOnly listOf()

            val emailAddress = dbRetailer.ownerUser?.emailAddress?.emailAddress
                ?: return@callReplicaReadOnly listOf()

            session.createYawnProjectedCriteria(DbBrandCustomerTable) { brandCustomer ->
                addEq(brandCustomer.emailAddress, emailAddress)
                addEq(brandCustomer.deleted, false)
                addEq(brandCustomer.type, BrandCustomer.Type.ACCOUNT)
                addIn(brandCustomer.source, BrandCustomerSourceInfo.explicitlyUploadedByBrandSources)
                project(brandCustomer.brandToken)
            }
                .list()
        }
    }
}

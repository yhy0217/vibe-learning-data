package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandCustomer

internal object BrandCustomerQueries : EntityQueries<DbBrandCustomer>(DbBrandCustomer::class.java) {
    fun findAccountBrandTokensByEmailAddressAndSources(
        session: ReadSession,
        emailAddress: String,
        sources: Collection<BrandCustomer.Source>,
    ): List<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { brandCustomer ->
            addEq(brandCustomer.emailAddress, emailAddress)
            addEq(brandCustomer.deleted, false)
            addEq(brandCustomer.type, BrandCustomer.Type.ACCOUNT)
            addIn(brandCustomer.source, sources)
            project(brandCustomer.brandToken)
        }.list()
    }

    fun findBrandTokensByEmailAddressAndExcludedSources(
        session: ReadSession,
        retailerEmail: String,
        excludedSources: List<BrandCustomer.Source>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { brandCustomer ->
            addEq(brandCustomer.emailAddress, retailerEmail)
            addNotIn(brandCustomer.source, excludedSources)
            addEq(brandCustomer.deleted, false)
            project(brandCustomer.brandToken)
        }.set()
    }

    fun findBrandTokensByRetailerTokenAndSources(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        sources: Collection<BrandCustomer.Source>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { brandCustomer ->
            addEq(brandCustomer.retailerToken, retailerToken)
            addIn(brandCustomer.source, sources)
            addEq(brandCustomer.deleted, false)
            project(brandCustomer.brandToken)
        }.set()
    }

    fun findBrandTokensByRetailerTokenAndExcludedSources(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        excludedSources: List<BrandCustomer.Source>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { brandCustomer ->
            addEq(brandCustomer.retailerToken, retailerToken)
            addNotIn(brandCustomer.source, excludedSources)
            addEq(brandCustomer.deleted, false)
            project(brandCustomer.brandToken)
        }.set()
    }
}

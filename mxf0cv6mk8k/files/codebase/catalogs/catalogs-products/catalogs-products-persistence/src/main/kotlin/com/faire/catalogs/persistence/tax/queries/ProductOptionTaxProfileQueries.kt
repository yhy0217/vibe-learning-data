package com.faire.catalogs.persistence.tax.queries

import com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile
import com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfileTable
import com.faire.common.ProductTaxProfileData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections
import com.google.common.hash.HashCode

object ProductOptionTaxProfileQueries :
    EntityQueries<DbCatalogProductOptionTaxProfile>(DbCatalogProductOptionTaxProfile::class.java) {
    fun singleOrNullByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbCatalogProductOptionTaxProfile? {
        return session.createYawnCriteria(DbCatalogProductOptionTaxProfileTable) { taxProfiles ->
            addEq(taxProfiles.productOptionToken, productOptionToken)
        }.uniqueResult()
    }

    fun findAllByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogProductOptionTaxProfile> {
        return session.createYawnCriteria(DbCatalogProductOptionTaxProfileTable) { taxProfiles ->
            val productOptions = join(taxProfiles.productOption)
            addEq(productOptions.productToken, productToken)
        }.list()
    }

    fun findTaxProfilesByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        val hashesByProductOptionToken =
            session.createYawnProjectedCriteria(DbCatalogProductOptionTaxProfileTable) { taxProfiles ->
                addIn(taxProfiles.productOptionToken, productOptionTokens)
                addIsNotNull(taxProfiles.reduceRatesSha256Hash)
                project(YawnProjections.pair(taxProfiles.productOptionToken, taxProfiles.reduceRatesSha256Hash))
            }.list().mapNotNull { (productOptionToken, reducedRatesHash) ->
                reducedRatesHash?.let { productOptionToken to HashCode.fromBytes(it) }
            }.toMap()

        val profilesByHash = ProductTaxProfileQueries
            .findByReducedRateHashes(session, hashesByProductOptionToken.values.toSet().map { it.asBytes() })
            .associate { profile ->
                HashCode.fromBytes(profile.reduceRatesSha256Hash) to ProductTaxProfileData(
                    reducedRates = profile.reducedRates,
                    countryTaxTreatment = profile.countryTaxTreatment,
                )
            }

        return hashesByProductOptionToken.mapNotNull { (productOptionToken, hash) ->
            profilesByHash[hash]?.let { productOptionToken to it }
        }.toMap()
    }
}

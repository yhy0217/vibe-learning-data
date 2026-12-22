// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.ProductTaxProfileData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections
import com.google.common.hash.HashCode

object ProductOptionTaxProfileQueries :
    EntityQueries<DbBackendProductOptionTaxProfile>(DbBackendProductOptionTaxProfile::class.java) {

    fun singleOrNullByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbBackendProductOptionTaxProfile? {
        return session.createYawnCriteria(DbBackendProductOptionTaxProfileTable) { taxProfiles ->
            addEq(taxProfiles.productOptionToken, productOptionToken)
        }.uniqueResult()
    }

    fun findTaxProfilesByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        val hashesByProductOptionToken =
            session.createYawnProjectedCriteria(DbBackendProductOptionTaxProfileTable) { taxProfiles ->
                addIn(taxProfiles.productOptionToken, productOptionTokens)
                addIsNotNull(taxProfiles.reduceRatesSha256Hash)
                project(YawnProjections.pair(taxProfiles.productOptionToken, taxProfiles.reduceRatesSha256Hash))
            }.list().mapNotNull { (productOptionToken, reducedRatesHash) ->
                reducedRatesHash?.let { productOptionToken to HashCode.fromBytes(it) }
            }.toMap()

        val profilesByHash = ProductTaxProfileQueries
            .findByReducedRatesHashes(session, hashesByProductOptionToken.values.toSet().map { it.asBytes() })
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

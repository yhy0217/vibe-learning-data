package com.faire.carts.exclusivity

import com.faire.carts.persistence.BrandRelationshipQueries
import com.faire.carts.persistence.ExclusivityAgreementQueries
import com.faire.carts.persistence.ProtectedZipCodeQueries
import com.faire.carts.persistence.RetailerQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.time.Clock
import com.faire.exclusivity.ExclusivityDataLoader
import com.faire.exclusivity.ExclusivityDataLoader.Companion.NO_EXCLUSIVITY_PROTECTION_STATES
import com.faire.exclusivity.RetailerExclusivityInfo
import com.faire.persistence.Transactor
import com.faire.retailers.RadiusCalculator.Companion.FAIRE_DIRECT_RELATIONSHIP_REASONS
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsExclusivityDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : ExclusivityDataLoader {

    override fun getRetailerData(retailerToken: Token<RETAILER>): RetailerExclusivityInfo? {
        return transactor.callPrimaryReadOnly { session ->
            RetailerQueries.findByTokenOrNull(session, retailerToken)?.let { dbRetailer ->
                RetailerExclusivityInfo(
                    bestAddressH3Index = dbRetailer.bestAddressH3Index?.h3Index,
                    country = dbRetailer.country,
                    isOnlineOnly = dbRetailer.onlineOnly,
                    bestAddressPostalCode = dbRetailer.bestAddressPostalCode,
                )
            }
        }
    }

    override fun getActiveAgreementsForRetailer(retailerToken: Token<RETAILER>): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = null,
            )
        }
    }

    override fun getAgreementTokensWithoutExclusivityProtection(
        agreementTokens: Set<Token<EXCLUSIVITY_AGREEMENT>>,
    ): Set<Token<EXCLUSIVITY_AGREEMENT>> {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findByTokens(session, agreementTokens)
                .asSequence()
                .filter { it.state in NO_EXCLUSIVITY_PROTECTION_STATES }
                .mapToSet { it.token }
        }
    }

    override fun getZipCodeBlockedBrands(zipCode: String, now: DateTime): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            ProtectedZipCodeQueries.findAllBrandsBlockingSalesInZipCode(session, zipCode, now)
        }
    }

    override fun filterFaireDirectBrands(
        retailerToken: Token<RETAILER>,
        blockedBrands: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        val faireDirectBrandTokens = transactor.callPrimaryReadOnly { session ->
            BrandRelationshipQueries.filterBrandsWithFaireDirectRelationships(
                session = session,
                retailerToken = retailerToken,
                brandTokens = blockedBrands,
                now = clock.currentDateTime(),
                reasons = FAIRE_DIRECT_RELATIONSHIP_REASONS,
            )
        }
        return blockedBrands - faireDirectBrandTokens
    }
}

package com.faire.layout.exclusivity

import com.faire.address.FaireEncodedH3Index
import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullKeys
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandSpecificCreditQueries
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXCLUSIVITY_AGREEMENT_PAYMENT_PERIOD_IN_DAYS = 30

@Singleton
internal class LayoutNeighbourRestrictionCalculator @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val radiusCalculator: RadiusCalculator,
) {
    fun hasRetailerNeighboursWithAgreementsWithinPaymentPeriodByBrandToken(
        brandTokens: Set<Token<BRAND>>,
        faireExclusivityZoneData: FaireExclusivityZoneData,
        neighboursH3IndexPrefixes: Set<FaireEncodedH3Prefix>,
    ): Map<Token<BRAND>, Boolean> {
        val agreementsH3IndexPrefixesByBrandToken = transactor.callReplicaReadOnly { session ->
            getH3IndexPrefixesWithAgreementsWithinPaymentPeriodForBrands(
                session,
                brandTokens,
                faireExclusivityZoneData,
            )
        }
        return brandTokens.associateWith { brandToken ->
            agreementsH3IndexPrefixesByBrandToken[brandToken]?.any { it in neighboursH3IndexPrefixes } == true
        }
    }

    fun hasRetailerNeighboursWithExclusivityCreditBalance(
        brandTokens: Set<Token<BRAND>>,
        faireExclusivityZoneData: FaireExclusivityZoneData,
        neighboursH3IndexPrefixes: Set<FaireEncodedH3Prefix>,
    ): Map<Token<BRAND>, Boolean> {
        val creditHolderPrefixesByBrandToken = transactor.callReplicaReadOnly { session ->
            getCreditHolderH3IndexPrefixesForBrands(
                session,
                brandTokens,
                faireExclusivityZoneData,
            )
        }
        return brandTokens.associateWith { brandToken ->
            creditHolderPrefixesByBrandToken[brandToken]?.any { it in neighboursH3IndexPrefixes } == true
        }
    }

    private fun getCreditHolderH3IndexPrefixesForBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        faireExclusivityZoneData: FaireExclusivityZoneData,
    ): Map<Token<BRAND>, Set<FaireEncodedH3Prefix>> {
        val creditsWithBalance = BrandSpecificCreditQueries.findNonExpiredExclusivityCreditsWithBalanceForBrands(
            session = session,
            brandTokens = brandTokens,
            now = clock.currentDateTime(),
        )
        val h3IndexesByRetailerToken = RetailerQueries.getBestAddressH3IndexesByTokens(
            session = session,
            retailerTokens = creditsWithBalance.mapNotNullToSet { it.retailerToken },
        )
        return creditsWithBalance
            .groupBy { it.brandToken }
            .filterNotNullKeys()
            .mapValues { (_, credits) ->
                radiusCalculator.getEncodedH3IndexPrefixes(
                    credits.mapNotNullToSet { h3IndexesByRetailerToken[it.retailerToken] },
                    faireExclusivityZoneData.faireExclusivityZoneParameters.resolution,
                )
            }
    }

    private fun getH3IndexPrefixesWithAgreementsWithinPaymentPeriodForBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        faireExclusivityZoneData: FaireExclusivityZoneData,
    ): Map<Token<BRAND>, Set<FaireEncodedH3Prefix>> {
        return ExclusivityAgreementQueries.findUnpaidAgreementsByBrandTokens(
            session = session,
            brandTokens = brandTokens,
            endAtFrom = clock.currentDateTime().minusDays(EXCLUSIVITY_AGREEMENT_PAYMENT_PERIOD_IN_DAYS),
        )
            .groupBy { dbAgreement -> dbAgreement.brandToken }
            .mapValues { (_, dbAgreements) ->
                val agreementsH3Indexes = dbAgreements.mapToSet { FaireEncodedH3Index(it.applicableGeoIndex) }
                radiusCalculator.getEncodedH3IndexPrefixes(
                    agreementsH3Indexes,
                    faireExclusivityZoneData.faireExclusivityZoneParameters.resolution,
                )
            }
    }
}

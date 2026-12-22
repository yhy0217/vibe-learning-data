package com.faire.layout.exclusivity

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.cache.WireCache
import com.faire.core.time.Clock
import com.faire.exclusivity.BrandExclusivityAgreementDataLoader
import com.faire.exclusivity.ExclusivityDataLoader
import com.faire.exclusivity.ExclusivityDataLoader.Companion.NO_EXCLUSIVITY_PROTECTION_STATES
import com.faire.exclusivity.RetailerExclusivityInfo
import com.faire.exclusivity_access.ExclusivityAccessDataLoader
import com.faire.exclusivity_agreement.RetailerCreditRiskDataLoader
import com.faire.exclusivity_promo.ExclusivityPromoDataLoader
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.BrandRelationshipQueries
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.layout.persistence.PaymentQueries
import com.faire.layout.persistence.ProtectedZipCodeQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.toRetailerProto
import com.faire.persistence.Transactor
import com.faire.proto.data.Retailer
import com.faire.proto.inference.offline_features.OfflineDoubleFeatureName
import com.faire.proto.inference.offline_features.OfflineFeatureServingGroupName
import com.faire.retailers.RadiusCalculator.Companion.FAIRE_DIRECT_RELATIONSHIP_REASONS
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.OfflineFeatureStore
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutExclusivityDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val offlineFeatureStore: OfflineFeatureStore,
    private val wireCache: WireCache,
) : ExclusivityDataLoader,
    BrandExclusivityAgreementDataLoader,
    ExclusivityAccessDataLoader,
    ExclusivityPromoDataLoader,
    RetailerCreditRiskDataLoader {

    override fun getRetailer(retailerToken: Token<RETAILER>): Retailer {
        val layoutRetailer = wireCache.getRetailer(retailerToken)
            ?: throw notFound(retailerToken, "Couldn't find LayoutRetailer with token ${retailerToken.id}")
        if (layoutRetailer.blockedFromExclusivity == null || layoutRetailer.bankrupted == null) {
            throw notFound(
                retailerToken,
                "LayoutRetailer ${retailerToken.id} has no replicated exclusivity eligibility flags",
            )
        }
        return layoutRetailer.toRetailerProto()
    }

    override fun getRetailerData(retailerToken: Token<RETAILER>): RetailerExclusivityInfo? {
        return transactor.callPrimaryReadOnly { session ->
            RetailerQueries.findByTokenOrNull(session, retailerToken)?.let { dbRetailer ->
                RetailerExclusivityInfo(
                    bestAddressH3Index = dbRetailer.bestAddressH3Index?.h3Index,
                    country = dbRetailer.country,
                    isOnlineOnly = dbRetailer.isOnlineOnly(),
                    bestAddressPostalCode = dbRetailer.bestAddressPostalCode,
                )
            }
        }
    }

    override fun getActiveAgreementsForRetailer(retailerToken: Token<RETAILER>): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            // Use the same logic as LayoutRadiusCalculator for exact equivalence
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = null,
            )
        }
    }

    override fun getActiveAgreementsForRetailerAndBrand(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
            )
        }
    }

    override fun getUnsettledAgreementBrandTokens(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>?,
        now: DateTime,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findUnsettledExclusivityAgreementBrandTokens(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
                now = now,
            )
        }
    }

    override fun retailerHasActiveExclusivityAgreement(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.hasActiveExclusivityAgreement(
                session = session,
                retailerToken = retailerToken,
            )
        }
    }

    override fun retailerHasUnsettledExclusivityAgreements(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.hasUnsettledExclusivityAgreement(
                session = session,
                retailerToken = retailerToken,
            )
        }
    }

    override fun retailerHasExpiredUnpaidExclusivityAgreement(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.hasExpiredUnpaidAgreement(
                session = session,
                retailerToken = retailerToken,
            )
        }
    }

    override fun retailerHasOverdueBrandOrders(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandOrderQueries.retailerHasOverdueBrandOrders(
                session = session,
                retailerToken = retailerToken,
            )
        }
    }

    override fun retailerHasCompletedPaymentForBrandOrderInPeriod(
        retailerToken: Token<RETAILER>,
        startDate: DateTime,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            PaymentQueries.retailerHasCompletedPaymentForBrandOrderInPeriod(
                session = session,
                retailerToken = retailerToken,
                startDate = startDate,
            )
        }
    }

    override fun getRetailerCreditRiskRating(retailerToken: Token<RETAILER>): Double? {
        return offlineFeatureStore.getFeatures(
            identifiers = listOf(FeatureIdentifierUtil.generateRetailerIdentifier(retailerToken)),
            requestedDoubleFeatures = setOf(OfflineDoubleFeatureName.RETAILER_CREDIT_RISK_RATING_V0),
            requestedGroup = OfflineFeatureServingGroupName.MONOLITH_FEATURE_SERVING_GROUP,
        ).getFeaturesForRetailer(retailerToken)?.doubleFeatures?.firstNotNullOfOrNull { it.value.value_ }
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

    override fun firstSuccessfulBrandOrderCreatedAt(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DateTime? {
        return transactor.callReplicaReadOnly { session ->
            BrandOrderQueries.firstSuccessfulBrandOrderCreatedAt(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
            )
        }
    }
}

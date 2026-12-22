package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.address.GlobalPostalCodes
import com.faire.address.GlobalPostalCodes.CountryAndPostalCode
import com.faire.address.LegacyStateOrProvince
import com.faire.address.PostalCodeNormalizer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.machine_learning.xgboost.XGBoostModel.ProductRankingModelConfig.SAGEMAKER_CONSOLIDATED_BRAND_RANKER_DL_V0
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.geoip.GeoIpProvider
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV0Caller
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData.BestAddress
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.context.CurrentBrandContext
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.ranking.systems.brandbased.common.BrandBasedFeaturesContext
import com.faire.search.ranking.systems.brandbased.common.BrandRankingContext
import com.faire.search.ranking.systems.brandbased.common.userinteraction.BrandBasedUserInteractionFeaturesContext
import com.faire.shipments.boosting.BrandShippingPostalInformation
import com.faire.shipments.boosting.BrandShippingPostalInformationDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

class LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>(
    private val context: BrandRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val clock: Clock,
    private val promotedType: String,
    private val geoIpProvider: GeoIpProvider,
    private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val globalPostalCodes: GlobalPostalCodes,
    private val streamingFeatureStore: StreamingFeatureStore,
    private val dataLoader: DataLoader,
    private val isLoggedInMetricLabel: Boolean,
    private val surfaceMetricLabel: String,
) : LayoutInferenceCandidateScoringModel<RankingBrand>()
    where FEATURES_CONTEXT : BrandBasedFeaturesContext,
          USER_INTERACTION_CONTEXT : BrandBasedUserInteractionFeaturesContext {

    override fun getName(): String {
        val modelFilenamePrefix = SAGEMAKER_CONSOLIDATED_BRAND_RANKER_DL_V0.modelConfig.modelFilenamePrefix!!
        return "$modelFilenamePrefix:$modelFilenamePrefix"
    }

    override fun scoreCandidates(candidates: List<RankingBrand>): List<ModelCandidateScore> {
        val searchBrands = dataLoader.getConsolidatedBrandRankerBrands(candidates.mapToSet { it.token })

        val brandTokensToPostalInformation = brandShippingCostPostalInformationDataProvider.get(searchBrands.keys)

        val brandTokenToCountryAndPostalCode = searchBrands.mapValues { (_, brand) ->
            getGlobalBrandCountryAndPostalCodes(
                brand,
                brandTokensToPostalInformation,
            )
        }

        val globalCountryAndPostalCodes = brandTokenToCountryAndPostalCode.values.filterNotNull() +
            listOfNotNull(retailerGlobalCountryAndPostalCode)

        val countryAndPostalCodeToCoordinatesMap = globalPostalCodes.batchGetLatLong(globalCountryAndPostalCodes)

        val retailerCoordinates = countryAndPostalCodeToCoordinatesMap[retailerGlobalCountryAndPostalCode]
            ?: rankingSessionData.bestAddress?.latLong

        val brandToCoordinatesLookup = brandTokenToCountryAndPostalCode
            .mapValues { (_, countryAndPostalCode) ->
                countryAndPostalCodeToCoordinatesMap[countryAndPostalCode]
            }
            .filterNotNullValues()

        val request = ConsolidatedBrandRankerDeepLearningV0Caller.createRequest(
            items = candidates.map { candidateBrand ->
                val brand = searchBrands[candidateBrand.token]

                ConsolidatedBrandRankerDeepLearningV0Caller.RequestItem(
                    brand_token = brand?.token?.id,
                    is_new_brand = brand?.isNew(clock.currentDateTime()),
                    brand_latitude = brandToCoordinatesLookup[brand?.token]?.latitude,
                    brand_longitude = brandToCoordinatesLookup[brand?.token]?.longitude,
                    brand_minimum_order_cents = brand?.firstOrderMinimumAmountCents?.toDouble(),
                    candidate_brand_token = brand?.token?.id,
                )
            },
            request_id = requestId,
            is_logged_in_metric_label = isLoggedInMetricLabel,
            surface_metric_label = surfaceMetricLabel,
            is_retailer_logged_out = rankingSessionData.retailerToken == null,
            promoted_type = promotedType,
            retailer_continent = retailerContinent,
            retailer_country = retailerCountry,
            retailer_token = rankingSessionData.retailerToken?.id,
            retailer_tradezone = retailerTradezone,
            store_type = retailerStoreType,
            current_brand_token = currentBrand?.token?.id,
            last_nux_query = lastNuxQuery,
            retailer_latitude = retailerCoordinates?.latitude,
            retailer_latitude_ip = retailerIpAddressLatLong?.latitude,
            retailer_longitude = retailerCoordinates?.longitude,
            retailer_longitude_ip = retailerIpAddressLatLong?.longitude,
            retailer_state = retailerState,
            source_brand_token = currentBrand?.token?.id,
            identifier_type = "brand",
            source = context.getSource(),
        )

        val response = inferencePipelineServiceClient.ConsolidatedBrandRankerDeepLearningV0()
            .safeExecute(request) { _, e -> throw e }

        val responseItemsByBrandToken = ConsolidatedBrandRankerDeepLearningV0Caller.unpackResponse(response)
            .associateBy { it.brand_token }

        return candidates.map { candidate ->
            val responseItem = responseItemsByBrandToken.getValue(candidate.token)
            val predictionScore = ModelCandidateScore(
                CandidateScore.Score.Known(responseItem.prediction_score),
                "${getName()}.prediction",
            )
            val calibratedScore = responseItem.calibrated_score?.let { score ->
                ModelCandidateScore(
                    CandidateScore.Score.Known(score),
                    "${getName()}.calibrated",
                    listOf(predictionScore),
                )
            }

            calibratedScore ?: predictionScore
        }
    }

    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> {
        return ConsolidatedBrandRankerDeepLearningV0Caller.finalModelFeatures
    }

    // All of these fields are dependent on the context and not the candidates so we only have to compute them once
    private val currentBrand = (context.getFeaturesContext() as? CurrentBrandContext)?.currentBrand
    private val rankingSessionData = context.getFeaturesContext().rankingSessionData
    private val requestId = checkNotNull(context.requestId) { "Must have non-null request ID to call Inference" }
    private val retailerCountry = rankingSessionData.country
    private val retailerContinent = Continent.getContinentFromCountry(retailerCountry)
    private val retailerTradezone = FeatureIdentifierUtil.generateTradezone(retailerCountry)
    private val retailerState = rankingSessionData.bestAddress?.state
    private val retailerStoreType = rankingSessionData.retailerStyleQuizStoreType
    private val retailerIpAddressLatLong = requestInformationProvider.getIfInScope()?.ipAddress?.let {
        geoIpProvider.getLatLongFromIpAddress(it)
    }
    private val retailerGlobalCountryAndPostalCode = getGlobalRetailerCountryAndPostalCodes(
        rankingSessionData.bestAddress,
    )
    private val lastNuxQuery = rankingSessionData.retailerToken?.id?.let { retailerTokenId ->
        streamingFeatureStore.getNonFeature(NonFeatureTypes.SearchedQueries, retailerTokenId)
            ?.searchedQueries
            ?.firstOrNull()
            ?.query
    }

    private fun getGlobalBrandCountryAndPostalCodes(
        brand: DataLoader.ConsolidatedBrandRankerBrands,
        brandToPostcodeMap: Map<Token<BRAND>, BrandShippingPostalInformation>,
    ): CountryAndPostalCode? {
        val brandCountry = brand.country ?: brand.state?.country() ?: return null
        val brandPostalCode = brandToPostcodeMap[brand.token]?.brandPostalCode ?: return null
        val parsedBrandPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = brandCountry,
            postalCode = brandPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(brandCountry, parsedBrandPostalCodes)
    }

    private fun getGlobalRetailerCountryAndPostalCodes(
        retailerAddress: BestAddress?,
    ): CountryAndPostalCode? {
        // Fall back to the retailer's non-session account country (always populated on
        // RankingSessionData) when the session address doesn't resolve one, so the postal
        // lookup still works for retailers without a live session address.
        val retailerCountry = retailerAddress?.country
            ?: retailerAddress?.state?.country()
            ?: rankingSessionData.country
        val retailerPostalCode = retailerAddress?.postalCode ?: return null
        val parsedRetailerPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = retailerCountry,
            postalCode = retailerPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(retailerCountry, parsedRetailerPostalCodes)
    }

    interface DataLoader {
        fun getConsolidatedBrandRankerBrands(
            tokens: Set<Token<BRAND>>,
        ): Map<Token<BRAND>, ConsolidatedBrandRankerBrands>

        data class ConsolidatedBrandRankerBrands(
            val token: Token<BRAND>,
            val name: String,
            val basedInCountry: String?,
            val basedInState: String?,
            val firstActiveAt: Long?,
            val firstOrderMinimumAmountCents: Long?,
            val primaryCategory: PrimaryCategory?,
        ) {
            val country: Country?
                get() = basedInCountry?.let { Country.from(it) }

            val state: LegacyStateOrProvince?
                get() = basedInState?.let { LegacyStateOrProvince.from(it) }

            fun isNew(now: DateTime): Boolean {
                return firstActiveAt != null && DateTime(firstActiveAt).isAfter(now.minusDays(30))
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val clock: Clock,
        private val geoIpProvider: GeoIpProvider,
        private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
        private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
        private val globalPostalCodes: GlobalPostalCodes,
        private val streamingFeatureStore: StreamingFeatureStore,
        private val dataLoader: DataLoader,
    ) {
        fun <FEATURES_CONTEXT, USER_INTERACTION_CONTEXT> create(
            context: BrandRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
            promotedType: String,
            isLoggedInMetricLabel: Boolean,
            surfaceMetricLabel: String,
        ): LayoutInferenceCandidateScoringModel<RankingBrand>
            where FEATURES_CONTEXT : BrandBasedFeaturesContext,
                  USER_INTERACTION_CONTEXT : BrandBasedUserInteractionFeaturesContext {
            return LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel(
                context = context,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                promotedType = promotedType,
                clock = clock,
                geoIpProvider = geoIpProvider,
                brandShippingCostPostalInformationDataProvider = brandShippingCostPostalInformationDataProvider,
                requestInformationProvider = requestInformationProvider,
                globalPostalCodes = globalPostalCodes,
                streamingFeatureStore = streamingFeatureStore,
                dataLoader = dataLoader,
                isLoggedInMetricLabel = isLoggedInMetricLabel,
                surfaceMetricLabel = surfaceMetricLabel,
            )
        }
    }
}

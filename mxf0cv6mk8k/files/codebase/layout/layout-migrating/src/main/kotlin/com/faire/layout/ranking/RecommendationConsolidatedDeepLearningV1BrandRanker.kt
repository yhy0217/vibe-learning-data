package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.address.GlobalPostalCodes
import com.faire.address.GlobalPostalCodes.CountryAndPostalCode
import com.faire.address.PostalCodeNormalizer
import com.faire.brand.BrandAttributeHelpers
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullKeys
import com.faire.common.filterNotNullValues
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.geoip.GeoIpProvider
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV1Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.common.RecommenderInferenceFeatureParser
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.proto.layout.LayoutBrand
import com.faire.ranking.AbstractRanker
import com.faire.ranking.Ranker
import com.faire.ranking.RankerMetric.EntityType
import com.faire.ranking.RankingSessionData.BestAddress
import com.faire.ranking.RankingSessionData.RankingSessionDataRetailer
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.retailers.RetailerGoogleStoreTypeFetcher
import com.faire.search.queryprocessing.QueryProcessResults
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.RealTimeRankingExecutor
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.recording.RawRankingCandidatesRecorder
import com.faire.shipments.boosting.BrandShippingPostalInformation
import com.faire.shipments.boosting.BrandShippingPostalInformationDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Using the consolidated brand ranker DL v1, this ranker will score brands based on their attributes
 */
class RecommendationConsolidatedDeepLearningV1BrandRanker(
    private val realTimeRankingExecutor: RealTimeRankingExecutor,
    private val context: RecommendationConsolidatedV01BrandRankerContext,
    private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
    private val rankingSessionDataFetcher: RankingSessionDataFetcher,
    private val globalPostalCodes: GlobalPostalCodes,
    private val clock: Clock,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val geoIpProvider: GeoIpProvider,
    private val userInteractionLogger: UserInteractionLogger,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val audience: RecommenderRetailer,
    private val env: Env,
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
) : AbstractRanker<ConsolidatedBrandRankerDeepLearningV1Caller, Token<BRAND>, RecommenderRetailer>(
    realTimeRankingExecutor = realTimeRankingExecutor,
) {
    override fun scoreCandidates(chunk: List<Token<BRAND>>): Map<Token<BRAND>, Map<String, Double>> {
        val brandTokensToBrands = layoutEntitiesProvider.getLayoutBrandsByToken(chunk)
        val brands = brandTokensToBrands.values

        val brandTokensToPostalInformation = brandShippingCostPostalInformationDataProvider.get(brandTokensToBrands.keys)

        val brandTokenToCountryAndPostalCode = brandTokensToBrands.mapValues { (_, brand) ->
            getGlobalBrandCountryAndPostalCodes(
                brand = brand,
                brandToPostcodeMap = brandTokensToPostalInformation,
            )
        }

        val globalCountryAndPostalCodes = brandTokenToCountryAndPostalCode.values.filterNotNull() +
            listOfNotNull(retailerGlobalCountryAndPostalCode)

        val countryAndPostalCodeToCoordinatesMap = globalPostalCodes.batchGetLatLong(globalCountryAndPostalCodes)

        val retailerCoordinates = countryAndPostalCodeToCoordinatesMap[retailerGlobalCountryAndPostalCode]
            ?: rankingSession.bestAddress?.latLong

        val brandToCoordinatesLookup = brandTokenToCountryAndPostalCode
            .mapValues { (_, countryAndPostalCode) ->
                countryAndPostalCodeToCoordinatesMap[countryAndPostalCode]
            }
            .filterNotNullValues()

        val request = ConsolidatedBrandRankerDeepLearningV1Caller.createRequest(
            items = brands.map { brand ->
                val brandToken = brand.token!!.toToken<BRAND>()
                ConsolidatedBrandRankerDeepLearningV1Caller.RequestItem(
                    brand_token = brand.token,
                    is_new_brand = BrandAttributeHelpers.isNewBrand(clock.currentDateTime(), brand.firstActiveAt),
                    brand_latitude = brandToCoordinatesLookup[brandToken]?.latitude,
                    brand_longitude = brandToCoordinatesLookup[brandToken]?.longitude,
                    brand_minimum_order_cents = brand.firstOrderMinimumAmount?.amountCents?.toDouble(),
                    candidate_brand_token = brand.token,
                )
            },
            request_id = requestId,
            is_retailer_logged_out = rankingSession.retailerToken == null,
            promoted_type = "ORGANIC",
            retailer_continent = retailerContinent,
            continent = retailerContinent,
            google_store_type = googleStoreType,
            retailer_country = retailerCountry,
            retailer_token = rankingSession.retailerToken?.id,
            retailer_tradezone = retailerTradeZone,
            store_type = retailerStoreType,
            current_brand_token = context.currentBrand?.token,
            last_nux_query = lastQuery?.getNormalizedRequestQueryText(),
            retailer_latitude = retailerCoordinates?.latitude,
            retailer_latitude_ip = retailerIpAddressLatLong?.latitude,
            retailer_longitude = retailerCoordinates?.longitude,
            retailer_longitude_ip = retailerIpAddressLatLong?.longitude,
            retailer_state = retailerState,
            source_brand_token = context.currentBrand?.token,
            identifier_type = "brand",
            source = null,
        )

        val response = inferencePipelineServiceClient.ConsolidatedBrandRankerDeepLearningV1().safeExecute(request) { _, _ ->
            InferencePipelineResponse()
        }

        val featuresByBrandTokens = response.itemFeatures
            .associateBy { it.features["brand_token"]?.stringValue }
            .filterNotNullKeys()

        return RecommenderInferenceFeatureParser.associateCandidateTokensWithScore(
            candidateTokens = chunk,
            featuresByTokens = featuresByBrandTokens,
            requestId = requestId,
            env = env,
        )
    }

    override fun getEntityType(): EntityType = EntityType.BRAND

    override fun getRankerName(): String = "ConsolidatedBrandRankerDeepLearningV1"

    override fun getTotalResultsToTake(): Int = context.resultsToTake

    override fun getIdentifier(candidate: Token<BRAND>): String = candidate.id

    override fun recordRawRankingCandidates(rawRankingCandidates: List<Pair<String, Map<String, Double>>>) {
        rawRankingCandidatesRecorder.recordRankingCandidates(
            rootRequestId = requestId,
            serviceRequestId = null,
            source = RankingSource.SIMILAR_BRANDS.toString(),
            featuresByTokens = rawRankingCandidates,
            candidateIdentifierType = FeatureIdentifierUtil.TYPE_BRAND,
            scoreNamePrefix = "consolidated_brand_ranker_dl_v1:consolidated_brand_ranker_dl_v1",
        )
    }

    override fun getScoringSize(): Int = RecommendationConsolidatedV01BrandRankerContext.SCORING_BATCH_SIZE

    private fun getGlobalBrandCountryAndPostalCodes(
        brand: LayoutBrand,
        brandToPostcodeMap: Map<Token<BRAND>, BrandShippingPostalInformation>,
    ): CountryAndPostalCode? {
        val brandCountry = brand.basedInCountry?.let { Country.fromIsoCode(it) } ?: return null
        val brandPostalCode = brandToPostcodeMap[brand.token?.toToken()]?.brandPostalCode ?: return null
        val parsedBrandPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = brandCountry,
            postalCode = brandPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(country = brandCountry, postalCode = parsedBrandPostalCodes)
    }

    private fun getRetailerCountryAndPostalCodes(
        retailerAddress: BestAddress?,
    ): CountryAndPostalCode? {
        val retailerCountry = retailerAddress?.country ?: retailerAddress?.state?.country() ?: return null
        val retailerPostalCode = retailerAddress?.postalCode ?: return null
        val parsedRetailerPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = retailerCountry,
            postalCode = retailerPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(country = retailerCountry, postalCode = parsedRetailerPostalCodes)
    }

    private fun getQueryProcessResults(): QueryProcessResults? {
        val lastQuery = userInteractionLog.getLatestProductSearchInteraction()?.query
        return if (lastQuery != null) {
            QueryProcessResults.createSimpleQueryProcessResults(lastQuery)
        } else {
            null
        }
    }

    /**
     * Below are the list of values that are not dependent on the candidates
     */
    private val requestId = context.requestId
    private val rankingSessionDataRetailer = RankingSessionDataRetailer.fromRecommenderRetailer(audience)
    private val rankingSession = rankingSessionDataFetcher.get(rankingSessionDataRetailer)
    private val retailerGlobalCountryAndPostalCode = getRetailerCountryAndPostalCodes(
        rankingSession.bestAddress,
    )
    private val retailerCountry = rankingSession.country
    private val retailerContinent = Continent.getContinentFromCountry(retailerCountry)
    private val retailerTradeZone = FeatureIdentifierUtil.generateTradezone(retailerCountry)
    private val retailerState = rankingSession.bestAddress?.state
    private val retailerStoreType = rankingSession.retailerStyleQuizStoreType
    private val googleStoreType = rankingSession.retailerToken?.let { googleStoreTypeFetcher.getGoogleStoreType(it) }
    private val retailerIpAddressLatLong = requestInformationProvider.getIfInScope()?.ipAddress?.let {
        geoIpProvider.getLatLongFromIpAddress(it)
    }
    private val userInteractionLog = userInteractionLogger.getUserInteractions()
    private val lastQuery = getQueryProcessResults()

    @Singleton
    class Factory @Inject internal constructor(
        private val realTimeRankingExecutor: RealTimeRankingExecutor,
        private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
        private val globalPostalCodes: GlobalPostalCodes,
        private val clock: Clock,
        private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
        private val geoIpProvider: GeoIpProvider,
        private val userInteractionLogger: UserInteractionLogger,
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val env: Env,
        private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
    ) : Ranker.Factory<
        RecommendationConsolidatedV01BrandRankerContext,
        ConsolidatedBrandRankerDeepLearningV1Caller,
        Token<BRAND>,
        RecommenderRetailer,
        > {
        override fun create(
            caller: ConsolidatedBrandRankerDeepLearningV1Caller,
            audience: RecommenderRetailer,
            context: RecommendationConsolidatedV01BrandRankerContext,
        ): Ranker<ConsolidatedBrandRankerDeepLearningV1Caller, Token<BRAND>, RecommenderRetailer> {
            return RecommendationConsolidatedDeepLearningV1BrandRanker(
                realTimeRankingExecutor = realTimeRankingExecutor,
                context = context,
                rawRankingCandidatesRecorder = rawRankingCandidatesRecorder,
                layoutEntitiesProvider = layoutEntitiesProvider,
                brandShippingCostPostalInformationDataProvider = brandShippingCostPostalInformationDataProvider,
                rankingSessionDataFetcher = rankingSessionDataFetcher,
                globalPostalCodes = globalPostalCodes,
                clock = clock,
                requestInformationProvider = requestInformationProvider,
                geoIpProvider = geoIpProvider,
                userInteractionLogger = userInteractionLogger,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                audience = audience,
                env = env,
                googleStoreTypeFetcher = googleStoreTypeFetcher,
            )
        }
    }
}

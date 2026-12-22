package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.brand.isNewBrand
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.filterNotNullKeys
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.http.safeExecute
import com.faire.core.session.UserSessionLocation
import com.faire.core.time.Clock
import com.faire.inference.generated.callers.ConsolidatedRankerV2Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.isNewProduct
import com.faire.layout.ranking.common.CategoryNameFetcher
import com.faire.layout.ranking.common.LastNuxQueryFetcher
import com.faire.layout.ranking.common.RecommenderInferenceFeatureParser
import com.faire.layout.recommendations.RecommendationConsolidatedV1ProductRankerContext
import com.faire.product.LayoutProductPriceProvider
import com.faire.proto.data.StringList
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.AbstractRanker
import com.faire.ranking.Ranker
import com.faire.ranking.RankerMetric.EntityType
import com.faire.ranking.RankingSessionData.RankingSessionDataRetailer
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.ranking.LastClickedRankingProductProvider
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.RealTimeRankingExecutor
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.recording.RawRankingCandidatesRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val CATEGORY_LEVEL_DIVIDER = "|"

/**
 * Using the consolidated V2 product ranker for recommendations.
 */
class RecommendationConsolidatedV2ProductRanker(
    private val realTimeRankingExecutor: RealTimeRankingExecutor,
    private val context: RecommendationConsolidatedV1ProductRankerContext,
    private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
    private val audience: RecommenderRetailer?,
    private val lastClickedRankingProductProvider: LastClickedRankingProductProvider,
    private val rankingSessionDataFetcher: RankingSessionDataFetcher,
    private val clock: Clock,
    private val productPriceProvider: LayoutProductPriceProvider,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val userLocationProvider: ActionScoped<UserSessionLocation>,
    private val categoryNameFetcher: CategoryNameFetcher,
    private val env: Env,
    lastNuxQueryFetcher: LastNuxQueryFetcher,
) : AbstractRanker<ConsolidatedRankerV2Caller, Token<PRODUCT>, RecommenderRetailer?>(
    realTimeRankingExecutor = realTimeRankingExecutor,
) {
    override fun scoreCandidates(chunk: List<Token<PRODUCT>>): Map<Token<PRODUCT>, Map<String, Double>> {
        val products = layoutEntitiesProvider.getLayoutProductsByToken(chunk).values
        val brands = layoutEntitiesProvider.getLayoutBrandsByToken(products.mapNotNull { it.brandToken?.toToken() })
        val taxonomyTypeToCategoryNames = categoryNameFetcher.getCategoryNamesByTaxonomyTypeTokenForProducts(
            products.map {
                it
            },
        )

        val request = ConsolidatedRankerV2Caller.createRequest(
            items = products.mapNotNull { product ->
                val brand = brands[product.brandToken?.toToken()] ?: return@mapNotNull null
                val maxOptionWholesalePriceUsdCents = productPriceProvider.getMaxOptionWholesalePriceUsdCents(product)?.toDouble()

                ConsolidatedRankerV2Caller.RequestItem(
                    brand_minimum_order_cents = brand.firstOrderMinimumAmount?.amountCents?.toDouble(),
                    brand_token = product.brandToken,
                    is_new_brand = brand.isNewBrand(clock.currentDateTime()),
                    is_new_product = product.isNewProduct(clock.currentDateTime()),
                    max_option_wholesale_price_usd_cents = maxOptionWholesalePriceUsdCents,
                    product_category_names = taxonomyTypeToCategoryNames[product.taxonomyType?.token?.toToken()],
                    product_created_at = product.createdAt,
                    product_description_keywords = product.description,
                    product_max_option_wholesale_price_cents = maxOptionWholesalePriceUsdCents,
                    product_searchable_attribute_values = null,
                    product_token = product.token,
                    product_wholesale_price_cents = maxOptionWholesalePriceUsdCents,
                    taxonomy_type_token = product.taxonomyTypeToken,
                )
            },
            request_id = requestId,
            current_created_at = clock.currentTimeMillis(),
            is_logged_in_metric_label = audience != null,
            surface_metric_label = context.sourceName,

            current_product_description = currentProduct?.description,
            current_product_max_option_wholesale_price_usd_cents = currentProductMaxOptionWholesalePriceUsdCents,
            current_product_name = currentProduct?.name,
            current_product_taxonomy_type_name = currentProduct?.taxonomyType?.name,
            current_product_taxonomy_type_token = currentProduct?.taxonomyType?.token,
            current_product_token = currentProduct?.token,

            // maybe same issue with fb_brand_tokens
            entry_point_brand_path_identifier = rankingSession.retailerEntryPointBrandPathIdentifiers.firstOrNull {
                it.split("|").size == categoryLevel
            },
            entry_point_brand_token = rankingSession.retailerEntryPointBrand?.id,
            entry_point_product_path_identifier = rankingSession.retailerEntryPointProductPathIdentifiers.firstOrNull {
                it.split("|").size == categoryLevel
            },
            entry_point_product_token = rankingSession.retailerEntryPointProduct?.id,
            entry_point_query = rankingSession.retailerEntryPointQuery,
            fd_brand_path_identifiers = StringList(rankingSession.retailerTop10FdBrandsPathIdentifiers),
            fd_brand_tokens = StringList(rankingSession.retailerTop10FdBrands.map { it.id }),
            is_retailer_logged_out = rankingSession.retailerToken == null,
            last_nux_product_description = lastNuxProduct?.description,
            last_nux_product_max_option_wholesale_price_usd_cents = lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
            last_nux_product_name = lastNuxProduct?.name,
            last_nux_product_taxonomy_type_name = lastNuxProduct?.taxonomyTypeName,
            last_nux_product_token = lastNuxProduct?.token?.id,
            last_nux_query = lastNuxQuery?.getNormalizedRequestQueryText(),
            offline_id = rankingSession.offlineId?.offlineId,
            path_identifier = context.categoryPathIdentifier,
            promoted_type = "ORGANIC",

            // Not applicable
            query = null,
            query_real_time_DCRFV0_embedding = null,
            query_real_time_MLRV3_embedding = null,
            query_real_time_MLRV4_embedding = null,
            query_real_time_QRPV1_embedding = null,
            query_real_time_vision_V1_embedding = null,

            retailer_board_product_set = StringList(rankingSession.retailerBoardProductSet.map { it.id }),
            retailer_cart_product_set = StringList(rankingSession.retailerCartProductSet.map { it.id }),
            retailer_continent = userCountry?.let { Continent.getContinentFromCountry(userCountry) },
            retailer_country = userCountry,
            retailer_order_product_set = StringList(rankingSession.retailerOrderProductSet.map { it.id }),
            retailer_prescraped_store_type_with_style_quiz_fallback = rankingSession.retailerClosestFaireStoreType
                ?: rankingSession.retailerStyleQuizStoreType,
            retailer_token = rankingSession.retailerToken?.id,
            retailer_tradezone = userCountry?.let { FeatureIdentifierUtil.generateTradezone(userCountry) },
            retailer_visit_product_set = StringList(rankingSession.retailerVisitProductSet.map { it.id }),
            store_type = rankingSession.retailerStyleQuizStoreType,
            surface = context.sourceName,
            identifier_type = null,
            source = null,
        )

        val response = inferencePipelineServiceClient.ConsolidatedRankerV2().safeExecute(request) { _, _ ->
            InferencePipelineResponse()
        }

        val featuresByProductTokens =
            response.itemFeatures.associateBy { it.features.getValue("product_token").stringValue }.filterNotNullKeys()

        return RecommenderInferenceFeatureParser.associateCandidateTokensWithScore(
            candidateTokens = chunk,
            featuresByTokens = featuresByProductTokens,
            requestId = requestId,
            env = env,
        )
    }

    override fun getEntityType(): EntityType = EntityType.PRODUCT

    override fun getRankerName(): String = "ConsolidatedRankerV2"

    override fun getRetrievalPurposeForMetrics(): String? = context.retrievalPurpose

    override fun getTotalResultsToTake(): Int = context.resultsToTake

    override fun getIdentifier(candidate: Token<PRODUCT>): String = candidate.id

    override fun recordRawRankingCandidates(rawRankingCandidates: List<Pair<String, Map<String, Double>>>) {
        rawRankingCandidatesRecorder.recordRankingCandidates(
            rootRequestId = requestId,
            serviceRequestId = null,
            source = rankingSource,
            featuresByTokens = rawRankingCandidates,
            candidateIdentifierType = FeatureIdentifierUtil.TYPE_PRODUCT,
            scoreNamePrefix = "consolidated_ranker_v2:consolidated_ranker_v2",
        )
    }

    override fun getScoringSize(): Int = 50

    /**
     * Below are the list of values that are not dependent on the candidates
     */
    private val currentProduct = context.currentProductToken?.let { layoutEntitiesProvider.getLayoutProduct(it) }
    private val requestId = context.requestId
    private val categoryPathIdentifier = context.categoryPathIdentifier
    private val currentProductMaxOptionWholesalePriceUsdCents = currentProduct?.let { currentProduct ->
        productPriceProvider.getMaxOptionWholesalePriceUsdCents(
            product = currentProduct,
        )?.toDouble()
    }
    private val lastNuxProduct = audience?.token?.let { lastClickedRankingProductProvider.getForRetailer(it) }
    private val rankingSessionDataRetailer = audience?.let {
        RankingSessionDataRetailer.fromRecommenderRetailer(audience)
    }
    private val rankingSession = rankingSessionDataFetcher.get(rankingSessionDataRetailer)
    private val categoryLevel = categoryPathIdentifier?.split(CATEGORY_LEVEL_DIVIDER)?.size
    private val lastNuxQuery = lastNuxQueryFetcher.getLastNuxQueryProcessResults(rankingSession.retailerToken)
    private val userCountry = audience?.country ?: userLocationProvider.getIfInScope()?.country

    private val rankingSource = RankingSource.SIMILAR_PRODUCTS_FROM_OTHER_BRANDS.toString()

    @Singleton
    class Factory @Inject internal constructor(
        private val realTimeRankingExecutor: RealTimeRankingExecutor,
        private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
        private val lastClickedRankingProductProvider: LastClickedRankingProductProvider,
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
        private val clock: Clock,
        private val productPriceProvider: LayoutProductPriceProvider,
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val userLocationProvider: ActionScoped<UserSessionLocation>,
        private val categoryNameFetcher: CategoryNameFetcher,
        private val lastNuxQueryFetcher: LastNuxQueryFetcher,
        private val env: Env,
    ) : Ranker.Factory<
        RecommendationConsolidatedV1ProductRankerContext,
        ConsolidatedRankerV2Caller,
        Token<PRODUCT>,
        RecommenderRetailer?,
        > {
        override fun create(
            caller: ConsolidatedRankerV2Caller,
            audience: RecommenderRetailer?,
            context: RecommendationConsolidatedV1ProductRankerContext,
        ): Ranker<ConsolidatedRankerV2Caller, Token<PRODUCT>, RecommenderRetailer?> {
            return RecommendationConsolidatedV2ProductRanker(
                realTimeRankingExecutor = realTimeRankingExecutor,
                context = context,
                rawRankingCandidatesRecorder = rawRankingCandidatesRecorder,
                audience = audience,
                lastClickedRankingProductProvider = lastClickedRankingProductProvider,
                rankingSessionDataFetcher = rankingSessionDataFetcher,
                clock = clock,
                productPriceProvider = productPriceProvider,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                layoutEntitiesProvider = layoutEntitiesProvider,
                userLocationProvider = userLocationProvider,
                categoryNameFetcher = categoryNameFetcher,
                lastNuxQueryFetcher = lastNuxQueryFetcher,
                env = env,
            )
        }
    }
}

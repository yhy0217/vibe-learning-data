package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.filterNotNullKeys
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.inference.generated.callers.BrandPageProductGridDeepLearningV1Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.isNewProduct
import com.faire.layout.machineTranslatedEnglishDescription
import com.faire.layout.ranking.common.CategoryNameFetcher
import com.faire.layout.ranking.common.LastNuxQueryFetcher
import com.faire.layout.ranking.common.RecommenderInferenceFeatureParser
import com.faire.product.LayoutProductPriceProvider
import com.faire.proto.data.StringList
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.AbstractRanker
import com.faire.ranking.PlatformTypeResolver
import com.faire.ranking.Ranker
import com.faire.ranking.RankerMetric.EntityType
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData.RankingSessionDataRetailer
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.providers.ProductDescriptionExtractedKeyWordsDynamoBackedDataProvider
import com.faire.recommendations.ranking.RecommendationBrandPageRankerContext
import com.faire.retailers.RetailerGoogleStoreTypeFetcher
import com.faire.retailers.RetailerStoreTypeDynamoBackedDataProvider
import com.faire.search.ranking.LastCartedRankingProductProvider
import com.faire.search.ranking.LastClickedRankingProductProvider
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.RealTimeRankingExecutor
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.recording.RawRankingCandidatesRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.DISCOVERY_RECOMMENDATIONS)

internal class RecommendationBrandPageDeepLearningV1ProductRanker(
    private val context: RecommendationBrandPageRankerContext,
    private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
    private val productPriceProvider: LayoutProductPriceProvider,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val productDescriptionExtractedKeyWordsDataProvider: ProductDescriptionExtractedKeyWordsDynamoBackedDataProvider,
    private val clock: Clock,
    private val categoryNameFetcher: CategoryNameFetcher,
    private val retailerStoreTypeDynamoBackedDataProvider: RetailerStoreTypeDynamoBackedDataProvider,
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val env: Env,
    audience: RecommenderRetailer,
    lastClickedRankingProductProvider: LastClickedRankingProductProvider,
    lastCartedRankingProductProvider: LastCartedRankingProductProvider,
    lastNuxQueryFetcher: LastNuxQueryFetcher,
    realTimeRankingExecutor: RealTimeRankingExecutor,
    rankingSessionDataFetcher: RankingSessionDataFetcher,
) : AbstractRanker<BrandPageProductGridDeepLearningV1Caller, Token<PRODUCT>, RecommenderRetailer>(
    realTimeRankingExecutor = realTimeRankingExecutor,
) {
    private val requestId = checkNotNull(context.requestId) { "Must have non-null request ID to call Inference" }
    private val retailerCountry = audience.country
    private val retailerContinent = Continent.getContinentFromCountry(retailerCountry)
    private val rankingSessionDataRetailer = RankingSessionDataRetailer.fromRecommenderRetailer(audience)
    private val rankingSessionData = rankingSessionDataFetcher.get(rankingSessionDataRetailer)
    private val retailerFallbackStoreType = rankingSessionData.retailerToken?.let { retailerToken ->
        retailerStoreTypeDynamoBackedDataProvider.getStoreType(retailerToken)
    }
    private val lastNuxQuery = lastNuxQueryFetcher.getLastNuxQueryProcessResults(rankingSessionData.retailerToken)
    private val lastNuxProduct = lastClickedRankingProductProvider.getForRetailer(audience.token)
    private val lastCartedProduct = lastCartedRankingProductProvider.getForRetailer(audience.token)

    override fun getEntityType(): EntityType = EntityType.PRODUCT

    override fun getRankerName(): String = "BrandPageRankerDeepLearningV1"

    override fun getTotalResultsToTake(): Int = context.resultsToTake

    override fun getIdentifier(candidate: Token<PRODUCT>): String = candidate.id

    override fun getScoringSize(): Int = 50

    override fun recordRawRankingCandidates(rawRankingCandidates: List<Pair<String, Map<String, Double>>>) {
        rawRankingCandidatesRecorder.recordRankingCandidates(
            rootRequestId = requestId,
            serviceRequestId = null,
            source = RankingSource.SIMILAR_PRODUCTS_FROM_SAME_BRAND.toString(),
            featuresByTokens = rawRankingCandidates,
            candidateIdentifierType = FeatureIdentifierUtil.TYPE_PRODUCT,
            scoreNamePrefix = "brand_page_product_grid_dl_v1:brand_page_product_grid_dl_v1",
        )
    }

    override fun scoreCandidates(chunk: List<Token<PRODUCT>>): Map<Token<PRODUCT>, Map<String, Double>> {
        val products = layoutEntitiesProvider.getLayoutProductsByToken(chunk).values

        val brandTokenForProducts = products.mapNotNullToSet { it.brandToken?.toToken<BRAND>() }.singleOrNull()
        if (brandTokenForProducts != context.brandToken) {
            logger.error(
                message = "Attempted to rank product recommendations from multiple brands using the Brand Page Deep Learning V1 Ranker",
                metadata = mapOf(
                    "productTokens" to chunk,
                    "requestedBrandToken" to context.brandToken,
                ),
            )
            return mapOf()
        }
        val brand = RankingBrand.fromLayoutBrand(layoutEntitiesProvider.getLayoutBrand(context.brandToken))

        val taxonomyTypeToCategoryNames = categoryNameFetcher
            .getCategoryNamesByTaxonomyTypeTokenForProducts(products.toList())

        val keywordsByToken: Map<String, String> = productDescriptionExtractedKeyWordsDataProvider
            .get(chunk.map { it.id })

        val isLoggedOut = rankingSessionData.retailerToken == null
        val request = BrandPageProductGridDeepLearningV1Caller.createRequest(
            use_new_brand_fallback = false,
            use_new_brand_new_product_fallback = false,
            use_predicted_rp_embedding_as_fallback = false,
            retailer_rp_predicted_gnn_embedding = null,
            items = products.map { product ->
                val categoryNames = product.taxonomyType?.token?.let { taxonomyTypeToken ->
                    taxonomyTypeToCategoryNames[taxonomyTypeToken.toToken()]
                }
                val maxOptionWholesalePriceUsdCents = productPriceProvider
                    .getMaxOptionWholesalePriceUsdCents(product)
                    ?.toDouble()

                BrandPageProductGridDeepLearningV1Caller.RequestItem(
                    product_token = product.token,
                    product_searchable_attribute_values = null, // we do not have this outside of the search service
                    is_new_product = product.isNewProduct(clock.currentDateTime()),
                    taxonomy_type_token = product.taxonomyType?.token,
                    product_category_names = categoryNames,
                    product_description_keywords = keywordsByToken[product.token]
                        ?: product.machineTranslatedEnglishDescription(),
                    product_created_at = product.createdAt,
                    max_option_wholesale_price_usd_cents = maxOptionWholesalePriceUsdCents,
                    product_wholesale_price_cents = maxOptionWholesalePriceUsdCents,
                    product_max_option_wholesale_price_cents = maxOptionWholesalePriceUsdCents,
                    brand_token = brand.token.id,
                )
            },
            request_id = requestId,
            promoted_type = "ORGANIC",
            identifier_type = "product",
            source = context.source,
            inference_mode = "INFERENCE",
            is_logged_in_metric_label = !isLoggedOut,
            surface_metric_label = context.source,
            curated_store_type = rankingSessionData.retailerCuratedStoreType,
            fallback_store_type = retailerFallbackStoreType,
            store_type = rankingSessionData.retailerStyleQuizStoreType,
            current_created_at = clock.currentTimeMillis(),
            is_retailer_logged_out = isLoggedOut,
            last_nux_product_token = lastNuxProduct?.token?.id,
            last_nux_product_name = lastNuxProduct?.name,
            last_nux_product_description = lastNuxProduct?.description,
            last_nux_product_max_option_wholesale_price_usd_cents = lastNuxProduct
                ?.maxOptionWholesalePriceUsdCents
                ?.toDouble(),
            last_nux_product_taxonomy_type_name = lastNuxProduct?.taxonomyTypeName,
            last_nux_query = lastNuxQuery?.getNormalizedQueryText(),

            country = retailerCountry,
            continent = retailerContinent,

            last_nux_atc_product_name = lastCartedProduct?.name,
            last_nux_atc_product_token = lastCartedProduct?.token?.id,
            last_nux_atc_product_taxonomy_type_name = lastCartedProduct?.taxonomyTypeName,

            // Recommendations are not query-driven; all query-related fields are null.
            query = null,
            query_real_time_MLRV4_embedding = null,
            query_real_time_MLRV5_embedding = null,
            query_real_time_QRPV1_embedding = null,
            query_real_time_vision_V1_embedding = null,

            retailer_board_product_set = StringList(rankingSessionData.retailerBoardProductSet.map { it.id }),
            retailer_cart_product_set = StringList(rankingSessionData.retailerCartProductSet.map { it.id }),
            retailer_order_product_set = StringList(rankingSessionData.retailerOrderProductSet.map { it.id }),
            retailer_visit_product_set = StringList(rankingSessionData.retailerVisitProductSet.map { it.id }),
            retailer_token = rankingSessionData.retailerToken?.id,
            retailer_country = retailerCountry,
            retailer_continent = retailerContinent,
            retailer_prescraped_store_type_with_style_quiz_fallback = rankingSessionData.retailerClosestFaireStoreType
                ?: rankingSessionData.retailerStyleQuizStoreType,
            retailer_tradezone = FeatureIdentifierUtil.generateTradezone(retailerCountry),
            google_store_type = rankingSessionData.retailerToken?.let { googleStoreTypeFetcher.getGoogleStoreType(it) },
            platform = PlatformTypeResolver.resolvePlatformType(actionScopedRequestInformation.getOrThrow()).name.lowercase(),
            final_model_features_to_not_compute = null,
        )

        val response = inferencePipelineServiceClient.BrandPageProductGridDeepLearningV1().safeExecute(request) { _, _ ->
            InferencePipelineResponse()
        }

        val featuresByProductTokens = response.itemFeatures
            .associateBy { it.features.getValue("product_token").stringValue }
            .filterNotNullKeys()
        return RecommenderInferenceFeatureParser.associateCandidateTokensWithScore(
            candidateTokens = chunk,
            featuresByTokens = featuresByProductTokens,
            requestId = requestId,
            env = env,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
        private val productPriceProvider: LayoutProductPriceProvider,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val productDescriptionExtractedKeyWordsDataProvider: ProductDescriptionExtractedKeyWordsDynamoBackedDataProvider,
        private val clock: Clock,
        private val categoryNameFetcher: CategoryNameFetcher,
        private val retailerStoreTypeDynamoBackedDataProvider: RetailerStoreTypeDynamoBackedDataProvider,
        private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val lastClickedRankingProductProvider: LastClickedRankingProductProvider,
        private val lastCartedRankingProductProvider: LastCartedRankingProductProvider,
        private val lastNuxQueryFetcher: LastNuxQueryFetcher,
        private val realTimeRankingExecutor: RealTimeRankingExecutor,
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
        private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
        private val env: Env,
    ) : Ranker.Factory<
        RecommendationBrandPageRankerContext,
        BrandPageProductGridDeepLearningV1Caller,
        Token<PRODUCT>,
        RecommenderRetailer,
        > {
        override fun create(
            caller: BrandPageProductGridDeepLearningV1Caller,
            audience: RecommenderRetailer,
            context: RecommendationBrandPageRankerContext,
        ): Ranker<BrandPageProductGridDeepLearningV1Caller, Token<PRODUCT>, RecommenderRetailer> {
            return RecommendationBrandPageDeepLearningV1ProductRanker(
                context = context,
                audience = audience,
                rawRankingCandidatesRecorder = rawRankingCandidatesRecorder,
                productPriceProvider = productPriceProvider,
                layoutEntitiesProvider = layoutEntitiesProvider,
                productDescriptionExtractedKeyWordsDataProvider = productDescriptionExtractedKeyWordsDataProvider,
                clock = clock,
                categoryNameFetcher = categoryNameFetcher,
                retailerStoreTypeDynamoBackedDataProvider = retailerStoreTypeDynamoBackedDataProvider,
                googleStoreTypeFetcher = googleStoreTypeFetcher,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                lastClickedRankingProductProvider = lastClickedRankingProductProvider,
                lastCartedRankingProductProvider = lastCartedRankingProductProvider,
                lastNuxQueryFetcher = lastNuxQueryFetcher,
                realTimeRankingExecutor = realTimeRankingExecutor,
                rankingSessionDataFetcher = rankingSessionDataFetcher,
                actionScopedRequestInformation = actionScopedRequestInformation,
                env = env,
            )
        }
    }
}

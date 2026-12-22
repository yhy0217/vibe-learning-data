package com.faire.layout.pipeline

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.address.GlobalPostalCodes
import com.faire.address.GlobalPostalCodes.CountryAndPostalCode
import com.faire.address.LatLong
import com.faire.address.LegacyStateOrProvince
import com.faire.address.PostalCodeNormalizer
import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.filterNotNullValues
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.env.ConfigVars
import com.faire.core.http.executeCatching
import com.faire.core.http.safeExecute
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.geoip.GeoIpProvider
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV0Caller
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV1Caller
import com.faire.inference.generated.callers.ConsolidatedBrandRankerV01Caller
import com.faire.inference.generated.callers.ConsolidatedBrandRankerV0Caller
import com.faire.inference.generated.callers.ConsolidatedRankerDLV0Caller
import com.faire.inference.generated.callers.ConsolidatedRankerDLV1Caller
import com.faire.inference.generated.callers.ConsolidatedRankerDLV2Caller
import com.faire.inference.generated.callers.ConsolidatedRankerV1Caller
import com.faire.inference.generated.callers.ConsolidatedRankerV2Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.fromLayoutProduct
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.data.Embedding
import com.faire.proto.data.StringList
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingProduct
import com.faire.ranking.RankingSessionData.BestAddress
import com.faire.ranking.RetailerNuxStatusResolver
import com.faire.ranking.RetailerNuxTokenLists
import com.faire.ranking.RetailerNuxTokenListsFetcher
import com.faire.ranking.isNewProduct
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.retailers.RetailerGoogleStoreTypeFetcher
import com.faire.search.calculateProductRetrievalSourceRankAggBordaCountMax1000
import com.faire.search.calculateProductRetrievalSourceRankAggMin
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.systems.inferenceSurfaceForRankingSource
import com.faire.search.types.RetrievalSourceRankConstants.RETRIEVAL_SOURCE_RANK_AGGREGATION_LIST
import com.faire.search.types.RetrievalSourceRankConstants.RETRIEVAL_SOURCE_RANK_BORDA_COUNT_LIST
import com.faire.shipments.boosting.BrandShippingPostalInformation
import com.faire.shipments.boosting.BrandShippingPostalInformationDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import kotlin.system.measureTimeMillis

class TestInferencePipelineJob(
    val requestId: String,
    val rankingProductTokenToDetails: Map<Token<PRODUCT>, RankingProductDetails>,
    val sessionLevelData: SessionLevelData?,
    val brandTokens: List<Token<BRAND>>,
    val sourceName: String? = null,
    val pipelineName: String? = null,
) : MqJob {
    data class SessionLevelData(
        val country: Country?,
        val lastQuery: String?,
        val query: String?,
        val retailerClosestFaireStoreType: String?,
        val retailerToken: String?,
        val retailerStoreType: String?,
        val retailerContinent: Continent?,
        val retailerCuratedStoreType: String?,
        val retailerState: LegacyStateOrProvince?,
        val offlineId: String?,
        val queryRealTimeDCRFV0Embedding: Embedding?,
        val queryRealTimeMLRV4Embedding: Embedding?,
        val queryRealTimeMLRV5Embedding: Embedding?,
        val queryRealTimeMLRV3Embedding: Embedding?,
        val queryRealTimeQRPV1Embedding: Embedding?,
        val queryRealTimeVisionV1Embedding: Embedding?,
        val retailerBoardProductSet: Set<Token<PRODUCT>>,
        val retailerCartProductSet: Set<Token<PRODUCT>>,
        val retailerInCartProductSet: Set<Token<PRODUCT>>,
        val retailerOrderProductSet: Set<Token<PRODUCT>>,
        val retailerVisitProductSet: Set<Token<PRODUCT>>,
        val userVisitId: String?,
        val userInteractionLog: UserInteractionLog?,
        val lastNuxProduct: RankingProduct?,
        val lastNuxQuery: String?,
        val retailerTop10FdBrands: List<Token<BRAND>>?,
        val rankingCategoryPathIdentifier: String?,
        val entryPointBrandPathIdentifiers: List<String>?,
        val entryPointProductPathIdentifiers: List<String>?,
        val entryPointBrandToken: Token<BRAND>?,
        val entryPointProductToken: Token<PRODUCT>?,
        val entryPointQuery: String?,
        val retailerTop10FdBrandsPathIdentifiers: List<String>?,
        val currentProduct: RankingProduct?,
        val ipAddress: String?,
        val bestAddress: BestAddress?,
        val currentBrand: RankingBrand?,
    )

    /**
     * Store any ranking product details that cannot be re-fetched later.
     */
    data class RankingProductDetails(
        // We need to keep the retrieval source ranks as we cannot easily re-fetch them later
        val retrievalSourceRank: Map<String, Int>,
    )
}

@Singleton
@TagProductArea(ProductArea.AWS_SAGEMAKER)
@Suppress("LongMethod")
class TestInferencePipelineJobHandler @Inject internal constructor(
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val clock: Clock,
    private val taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher,
    private val geoIpProvider: GeoIpProvider,
    private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
    private val globalPostalCodes: GlobalPostalCodes,
    private val configVars: ConfigVars,
    private val productPriceProvider: ProductPriceProvider,
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
    private val retailerNuxTokenListsFetcher: RetailerNuxTokenListsFetcher,
) : JobHandler<TestInferencePipelineJob> {
    override fun handle(job: TestInferencePipelineJob): JobRun {
        val rankingProducts = layoutEntitiesProvider.getLayoutProducts(job.rankingProductTokenToDetails.keys)
            .map { RankingProduct.fromLayoutProduct(it, productPriceProvider = productPriceProvider) }
        if (rankingProducts.isEmpty() && job.brandTokens.isEmpty()) {
            return JobRun.skip("No product tokens or brand tokens")
        }

        val brandTokens = rankingProducts.mapToSet { it.brandToken }.ifEmpty { job.brandTokens.toSet() }
        val inferencePipelineJobBrands = layoutEntitiesProvider
            .getLayoutBrandsByToken(brandTokens)
            .mapValues { entry ->
                InferencePipelineJobBrand(
                    token = entry.key,
                    basedInCountry = entry.value.basedInCountry,
                    basedInState = entry.value.basedInState,
                    name = entry.value.name!!,
                    firstActiveAt = entry.value.firstActiveAt,
                    firstOrderMinimumAmountCents = entry.value.firstOrderMinimumAmount?.amountCents,
                    primaryCategory = entry.value.primaryCategory,
                    activeProductsCount = entry.value.activeProductsCount,
                )
            }

        val taxonomyTypeToCategoryNames = taxonomyTypeCategoryFetcher
            .getCategoryDisplayNamesForTaxonomyTypeIds(
                rankingProducts
                    .asSequence()
                    .mapNotNullToSet { it.taxonomyTypeToken },
            )
            .mapValues { it.value.joinToString(" ") }

        // Use pipelineName from job (settings-based), fall back to configVars for backwards compatibility
        val pipelineName = job.pipelineName ?: configVars.getString(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_PIPELINE_NAME)
        // For backwards compatibility with configVars-based approach
        val sourceName = job.sourceName ?: configVars.getString(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_SOURCE)

        val elapsedTimeMillis = when (pipelineName) {
            "ConsolidatedBrandRankerV0" -> {
                val brandInputs = resolveBrandRankerShadowInputs(job, inferencePipelineJobBrands)

                val request = ConsolidatedBrandRankerV0Caller.createRequest(
                    request_id = job.requestId,
                    promoted_type = "SHADOW_TEST",
                    // Not used in Search
                    current_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    last_query = job.sessionLevelData?.lastQuery,
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_country = job.sessionLevelData?.country,
                    retailer_latitude = brandInputs.retailerCoordinates?.latitude,
                    retailer_latitude_ip = brandInputs.retailerIpAddressLatLong?.latitude,
                    retailer_longitude = brandInputs.retailerCoordinates?.longitude,
                    retailer_longitude_ip = brandInputs.retailerIpAddressLatLong?.longitude,
                    retailer_state = job.sessionLevelData?.retailerState,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country
                        ?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    // Not used in Search
                    source_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    store_type = job.sessionLevelData?.retailerStoreType,
                    identifier_type = null,
                    source = null,
                    items = job.brandTokens.map { brandToken ->
                        val brand = inferencePipelineJobBrands.getValue(brandToken)
                        ConsolidatedBrandRankerV0Caller.RequestItem(
                            brand_latitude = brandInputs.brandToCoordinatesLookup[brandToken]?.latitude,
                            brand_longitude = brandInputs.brandToCoordinatesLookup[brandToken]?.longitude,
                            brand_minimum_order_cents = brand.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand.token.id,
                            candidate_brand_token = brand.token.id,
                            is_new_brand = brand.isNew(clock.currentDateTime()),
                        )
                    },
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedBrandRankerV0().executeCatching(request)
                }
            }

            "ConsolidatedBrandRankerV01" -> {
                val brandInputs = resolveBrandRankerShadowInputs(job, inferencePipelineJobBrands)

                val request = ConsolidatedBrandRankerV01Caller.createRequest(
                    request_id = job.requestId,
                    promoted_type = "SHADOW_TEST",
                    // Not used in Search
                    current_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_country = job.sessionLevelData?.country,
                    retailer_latitude = brandInputs.retailerCoordinates?.latitude,
                    retailer_latitude_ip = brandInputs.retailerIpAddressLatLong?.latitude,
                    retailer_longitude = brandInputs.retailerCoordinates?.longitude,
                    retailer_longitude_ip = brandInputs.retailerIpAddressLatLong?.longitude,
                    retailer_state = job.sessionLevelData?.retailerState,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country
                        ?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    // Not used in Search
                    source_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    store_type = job.sessionLevelData?.retailerStoreType,
                    items = job.brandTokens.map { brandToken ->
                        val brand = inferencePipelineJobBrands.getValue(brandToken)
                        ConsolidatedBrandRankerV01Caller.RequestItem(
                            brand_latitude = brandInputs.brandToCoordinatesLookup[brandToken]?.latitude,
                            brand_longitude = brandInputs.brandToCoordinatesLookup[brandToken]?.longitude,
                            brand_minimum_order_cents = brand.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand.token.id,
                            candidate_brand_token = brand.token.id,
                            is_new_brand = brand.isNew(clock.currentDateTime()),
                        )
                    },
                    identifier_type = "brand",
                    feature_names_to_not_log = null,
                    disable_feature_logging = null,
                    source = null,
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedBrandRankerV01().executeCatching(request)
                }
            }

            "ConsolidatedBrandRankerDeepLearningV0" -> {
                val brandInputs = resolveBrandRankerShadowInputs(job, inferencePipelineJobBrands)

                val request = ConsolidatedBrandRankerDeepLearningV0Caller.createRequest(
                    request_id = job.requestId,
                    promoted_type = "SHADOW_TEST",
                    inference_mode = "SHADOW_TEST",
                    is_logged_in_metric_label = job.sessionLevelData?.retailerToken != null,
                    surface_metric_label = job.sourceName,
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    current_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_country = job.sessionLevelData?.country,
                    retailer_latitude = brandInputs.retailerCoordinates?.latitude,
                    retailer_latitude_ip = brandInputs.retailerIpAddressLatLong?.latitude,
                    retailer_longitude = brandInputs.retailerCoordinates?.longitude,
                    retailer_longitude_ip = brandInputs.retailerIpAddressLatLong?.longitude,
                    retailer_state = job.sessionLevelData?.retailerState,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country
                        ?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    source_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    store_type = job.sessionLevelData?.retailerStoreType,
                    items = job.brandTokens.map { brandToken ->
                        val brand = inferencePipelineJobBrands.getValue(brandToken)
                        ConsolidatedBrandRankerDeepLearningV0Caller.RequestItem(
                            brand_latitude = brandInputs.brandToCoordinatesLookup[brandToken]?.latitude,
                            brand_longitude = brandInputs.brandToCoordinatesLookup[brandToken]?.longitude,
                            brand_minimum_order_cents = brand.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand.token.id,
                            candidate_brand_token = brand.token.id,
                            is_new_brand = brand.isNew(clock.currentDateTime()),
                        )
                    },
                    identifier_type = "brand",
                    feature_names_to_not_log = null,
                    disable_feature_logging = null,
                    source = job.sourceName,
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedBrandRankerDeepLearningV0().executeCatching(request)
                }
            }

            "ConsolidatedBrandRankerDeepLearningV1" -> {
                val brandInputs = resolveBrandRankerShadowInputs(job, inferencePipelineJobBrands)

                val request = ConsolidatedBrandRankerDeepLearningV1Caller.createRequest(
                    request_id = job.requestId,
                    promoted_type = "SHADOW_TEST",
                    inference_mode = "SHADOW_TEST",
                    is_logged_in_metric_label = job.sessionLevelData?.retailerToken != null,
                    surface_metric_label = job.sourceName,
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    current_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    continent = job.sessionLevelData?.retailerContinent,
                    google_store_type = job.sessionLevelData?.retailerToken?.let {
                        googleStoreTypeFetcher.getGoogleStoreType(it.toToken())
                    },
                    retailer_country = job.sessionLevelData?.country,
                    retailer_latitude = brandInputs.retailerCoordinates?.latitude,
                    retailer_latitude_ip = brandInputs.retailerIpAddressLatLong?.latitude,
                    retailer_longitude = brandInputs.retailerCoordinates?.longitude,
                    retailer_longitude_ip = brandInputs.retailerIpAddressLatLong?.longitude,
                    retailer_state = job.sessionLevelData?.retailerState,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country
                        ?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    source_brand_token = job.sessionLevelData?.currentBrand?.token?.id,
                    store_type = job.sessionLevelData?.retailerStoreType,
                    items = job.brandTokens.map { brandToken ->
                        val brand = inferencePipelineJobBrands.getValue(brandToken)
                        ConsolidatedBrandRankerDeepLearningV1Caller.RequestItem(
                            brand_latitude = brandInputs.brandToCoordinatesLookup[brandToken]?.latitude,
                            brand_longitude = brandInputs.brandToCoordinatesLookup[brandToken]?.longitude,
                            brand_minimum_order_cents = brand.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand.token.id,
                            candidate_brand_token = brand.token.id,
                            is_new_brand = brand.isNew(clock.currentDateTime()),
                        )
                    },
                    identifier_type = "brand",
                    feature_names_to_not_log = null,
                    disable_feature_logging = null,
                    source = job.sourceName,
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedBrandRankerDeepLearningV1().executeCatching(request)
                }
            }

            "ConsolidatedRankerV1" -> {
                val userInteractionLog = job.sessionLevelData?.userInteractionLog
                val interactionsSinceLastMajorInteraction = userInteractionLog?.getInteractionsSinceLastMajorInteraction()
                val lastMajorInteraction = interactionsSinceLastMajorInteraction?.firstOrNull()

                val categoryLevel = job.sessionLevelData?.rankingCategoryPathIdentifier?.count { it == '|' }?.plus(1)
                val fdBrandCategories = job.sessionLevelData?.retailerTop10FdBrandsPathIdentifiers
                    ?.filter { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                    ?.let { StringList(it) }
                val entryPointProductPathIdentifier = job.sessionLevelData?.entryPointProductPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                val entryPointBrandPathIdentifier = job.sessionLevelData?.entryPointBrandPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }

                val request = ConsolidatedRankerV1Caller.createRequest(
                    request_id = job.requestId,
                    promoted_type = "SHADOW_TEST",
                    current_created_at = clock.currentTimeMillis(),
                    current_product_description = job.sessionLevelData?.currentProduct?.description,
                    current_product_max_option_wholesale_price_usd_cents = job.sessionLevelData?.currentProduct
                        ?.maxOptionWholesalePriceUsdCents
                        ?.toDouble(),
                    current_product_name = job.sessionLevelData?.currentProduct?.name,
                    current_product_taxonomy_type_name = job.sessionLevelData?.currentProduct?.taxonomyTypeName,
                    current_product_taxonomy_type_token = job.sessionLevelData?.currentProduct?.taxonomyTypeToken?.id,
                    current_product_token = job.sessionLevelData?.currentProduct?.token?.id,
                    entry_point_brand_path_identifier = entryPointBrandPathIdentifier,
                    entry_point_product_path_identifier = entryPointProductPathIdentifier,
                    entry_point_brand_token = job.sessionLevelData?.entryPointBrandToken?.id,
                    entry_point_product_token = job.sessionLevelData?.entryPointProductToken?.id,
                    entry_point_query = job.sessionLevelData?.entryPointQuery,
                    fd_brand_path_identifiers = fdBrandCategories,
                    fd_brand_tokens = job.sessionLevelData?.retailerTop10FdBrands?.toStringList(),
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    last_major_interaction_was_search = lastMajorInteraction?.productSearchInteraction != null,
                    last_nux_product_description = job.sessionLevelData?.lastNuxProduct?.description,
                    last_nux_product_max_option_wholesale_price_usd_cents =
                    job.sessionLevelData?.lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
                    last_nux_product_name = job.sessionLevelData?.lastNuxProduct?.name,
                    last_nux_product_taxonomy_type_name = job.sessionLevelData?.lastNuxProduct?.taxonomyTypeName,
                    last_nux_product_token = job.sessionLevelData?.lastNuxProduct?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    offline_id = job.sessionLevelData?.offlineId,
                    path_identifier = job.sessionLevelData?.rankingCategoryPathIdentifier,
                    query = job.sessionLevelData?.query,
                    query_real_time_DCRFV0_embedding = job.sessionLevelData?.queryRealTimeDCRFV0Embedding,
                    query_real_time_MLRV3_embedding = job.sessionLevelData?.queryRealTimeMLRV3Embedding,
                    query_real_time_MLRV4_embedding = job.sessionLevelData?.queryRealTimeMLRV4Embedding,
                    query_real_time_QRPV1_embedding = job.sessionLevelData?.queryRealTimeQRPV1Embedding,
                    query_real_time_vision_V1_embedding = job.sessionLevelData?.queryRealTimeVisionV1Embedding,
                    retailer_board_product_set = job.sessionLevelData?.retailerBoardProductSet?.toStringList(),
                    retailer_cart_product_set = job.sessionLevelData?.retailerCartProductSet?.toStringList(),
                    retailer_country = job.sessionLevelData?.country,
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_order_product_set = job.sessionLevelData?.retailerOrderProductSet?.toStringList(),
                    retailer_prescraped_store_type_with_style_quiz_fallback =
                    job.sessionLevelData?.retailerClosestFaireStoreType ?: job.sessionLevelData?.retailerStoreType,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    retailer_visit_product_set = job.sessionLevelData?.retailerVisitProductSet?.toStringList(),
                    store_type = job.sessionLevelData?.retailerStoreType,
                    user_interaction_request = FeatureIdentifierUtil.USER_INTERACTION_REQUEST_IDENTIFIER,
                    identifier_type = null,
                    source = null,
                    items = rankingProducts.map { rankingProduct ->
                        val brand = inferencePipelineJobBrands[rankingProduct.brandToken]

                        ConsolidatedRankerV1Caller.RequestItem(
                            brand_token = rankingProduct.brandToken.id,
                            product_token = rankingProduct.token.id,
                            product_searchable_attribute_values = rankingProduct.searchableAttributeValues.joinToString(" "),
                            max_option_wholesale_price_usd_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            is_new_product = rankingProduct.isNewProduct(clock.currentDateTime()),
                            is_new_brand = brand?.isNew(clock.currentDateTime()),
                            product_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_category_names = taxonomyTypeToCategoryNames[rankingProduct.taxonomyTypeToken],
                            product_description_keywords = rankingProduct.descriptionKeyWords,
                            product_created_at = rankingProduct.createdAt,
                            product_max_option_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            taxonomy_type_token = rankingProduct.taxonomyTypeToken?.id,
                        )
                    },
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedRankerV1().executeCatching(request)
                }
            }

            "ConsolidatedRankerV2" -> {
                val categoryLevel = job.sessionLevelData?.rankingCategoryPathIdentifier?.count { it == '|' }?.plus(1)
                val fdBrandCategories = job.sessionLevelData?.retailerTop10FdBrandsPathIdentifiers
                    ?.filter { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                    ?.let { StringList(it) }
                val entryPointProductPathIdentifier = job.sessionLevelData?.entryPointProductPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                val entryPointBrandPathIdentifier = job.sessionLevelData?.entryPointBrandPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                val surface = inferenceSurfaceForRankingSource(sourceName)
                val request = ConsolidatedRankerV2Caller.createRequest(
                    request_id = job.requestId,
                    promoted_type = "SHADOW_TEST",
                    current_created_at = clock.currentTimeMillis(),
                    current_product_description = job.sessionLevelData?.currentProduct?.description,
                    current_product_max_option_wholesale_price_usd_cents = job.sessionLevelData?.currentProduct
                        ?.maxOptionWholesalePriceUsdCents
                        ?.toDouble(),
                    current_product_name = job.sessionLevelData?.currentProduct?.name,
                    current_product_taxonomy_type_name = job.sessionLevelData?.currentProduct?.taxonomyTypeName,
                    current_product_taxonomy_type_token = job.sessionLevelData?.currentProduct?.taxonomyTypeToken?.id,
                    current_product_token = job.sessionLevelData?.currentProduct?.token?.id,
                    entry_point_brand_path_identifier = entryPointBrandPathIdentifier,
                    entry_point_product_path_identifier = entryPointProductPathIdentifier,
                    entry_point_brand_token = job.sessionLevelData?.entryPointBrandToken?.id,
                    entry_point_product_token = job.sessionLevelData?.entryPointProductToken?.id,
                    entry_point_query = job.sessionLevelData?.entryPointQuery,
                    fd_brand_path_identifiers = fdBrandCategories,
                    fd_brand_tokens = job.sessionLevelData?.retailerTop10FdBrands?.toStringList(),
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    last_nux_product_description = job.sessionLevelData?.lastNuxProduct?.description,
                    last_nux_product_max_option_wholesale_price_usd_cents =
                    job.sessionLevelData?.lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
                    last_nux_product_name = job.sessionLevelData?.lastNuxProduct?.name,
                    last_nux_product_taxonomy_type_name = job.sessionLevelData?.lastNuxProduct?.taxonomyTypeName,
                    last_nux_product_token = job.sessionLevelData?.lastNuxProduct?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    offline_id = job.sessionLevelData?.offlineId,
                    path_identifier = job.sessionLevelData?.rankingCategoryPathIdentifier,
                    query = job.sessionLevelData?.query,
                    query_real_time_DCRFV0_embedding = job.sessionLevelData?.queryRealTimeDCRFV0Embedding,
                    query_real_time_MLRV3_embedding = job.sessionLevelData?.queryRealTimeMLRV3Embedding,
                    query_real_time_MLRV4_embedding = job.sessionLevelData?.queryRealTimeMLRV4Embedding,
                    query_real_time_QRPV1_embedding = job.sessionLevelData?.queryRealTimeQRPV1Embedding,
                    query_real_time_vision_V1_embedding = job.sessionLevelData?.queryRealTimeVisionV1Embedding,
                    retailer_board_product_set = job.sessionLevelData?.retailerBoardProductSet?.toStringList(),
                    retailer_cart_product_set = job.sessionLevelData?.retailerCartProductSet?.toStringList(),
                    retailer_country = job.sessionLevelData?.country,
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_order_product_set = job.sessionLevelData?.retailerOrderProductSet?.toStringList(),
                    retailer_prescraped_store_type_with_style_quiz_fallback =
                    job.sessionLevelData?.retailerClosestFaireStoreType ?: job.sessionLevelData?.retailerStoreType,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    retailer_visit_product_set = job.sessionLevelData?.retailerVisitProductSet?.toStringList(),
                    store_type = job.sessionLevelData?.retailerStoreType,
                    surface = surface,
                    identifier_type = null,
                    source = null,
                    items = rankingProducts.map { rankingProduct ->
                        val brand = inferencePipelineJobBrands[rankingProduct.brandToken]

                        ConsolidatedRankerV2Caller.RequestItem(
                            brand_token = rankingProduct.brandToken.id,
                            brand_minimum_order_cents = brand?.firstOrderMinimumAmountCents?.toDouble(),
                            product_token = rankingProduct.token.id,
                            product_searchable_attribute_values = rankingProduct.searchableAttributeValues.joinToString(" "),
                            max_option_wholesale_price_usd_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            is_new_product = rankingProduct.isNewProduct(clock.currentDateTime()),
                            is_new_brand = brand?.isNew(clock.currentDateTime()),
                            product_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_category_names = taxonomyTypeToCategoryNames[rankingProduct.taxonomyTypeToken],
                            product_description_keywords = rankingProduct.descriptionKeyWords,
                            product_created_at = rankingProduct.createdAt,
                            product_max_option_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            taxonomy_type_token = rankingProduct.taxonomyTypeToken?.id,
                        )
                    },
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedRankerV2().executeCatching(request)
                }
            }

            "ConsolidatedRankerDLV0" -> {
                val categoryLevel = job.sessionLevelData?.rankingCategoryPathIdentifier?.count { it == '|' }?.plus(1)
                val fdBrandCategories = job.sessionLevelData?.retailerTop10FdBrandsPathIdentifiers
                    ?.filter { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                    ?.let { StringList(it) }
                val entryPointProductPathIdentifier = job.sessionLevelData?.entryPointProductPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                val entryPointBrandPathIdentifier = job.sessionLevelData?.entryPointBrandPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                // sourceName comes from job (settings-based) or configVars (backwards compatibility)
                val surfaceNameFromSource = job.sourceName ?: sourceName
                val surface = inferenceSurfaceForRankingSource(surfaceNameFromSource)
                val request = ConsolidatedRankerDLV0Caller.createRequest(
                    request_id = job.requestId,
                    use_new_brand_fallback = false,
                    use_new_brand_new_product_fallback = false,
                    use_predicted_rp_embedding_as_fallback = false,
                    retailer_rp_predicted_gnn_embedding = null,
                    promoted_type = "SHADOW_TEST",
                    current_created_at = clock.currentTimeMillis(),
                    is_logged_in_metric_label = job.sessionLevelData?.retailerToken != null,
                    surface_metric_label = surface,
                    inference_mode = "SHADOW_TEST",
                    identifier_type = "product",
                    current_product_description = job.sessionLevelData?.currentProduct?.description,
                    current_product_max_option_wholesale_price_usd_cents = job.sessionLevelData?.currentProduct
                        ?.maxOptionWholesalePriceUsdCents
                        ?.toDouble(),
                    current_product_name = job.sessionLevelData?.currentProduct?.name,
                    current_product_taxonomy_type_name = job.sessionLevelData?.currentProduct?.taxonomyTypeName,
                    current_product_taxonomy_type_token = job.sessionLevelData?.currentProduct?.taxonomyTypeToken?.id,
                    current_product_token = job.sessionLevelData?.currentProduct?.token?.id,
                    entry_point_brand_path_identifier = entryPointBrandPathIdentifier,
                    entry_point_product_path_identifier = entryPointProductPathIdentifier,
                    entry_point_brand_token = job.sessionLevelData?.entryPointBrandToken?.id,
                    entry_point_product_token = job.sessionLevelData?.entryPointProductToken?.id,
                    entry_point_query = job.sessionLevelData?.entryPointQuery,
                    fd_brand_path_identifiers = fdBrandCategories,
                    fd_brand_tokens = job.sessionLevelData?.retailerTop10FdBrands?.toStringList(),
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    last_nux_product_description = job.sessionLevelData?.lastNuxProduct?.description,
                    last_nux_product_max_option_wholesale_price_usd_cents =
                    job.sessionLevelData?.lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
                    last_nux_product_name = job.sessionLevelData?.lastNuxProduct?.name,
                    last_nux_product_taxonomy_type_name = job.sessionLevelData?.lastNuxProduct?.taxonomyTypeName,
                    last_nux_product_token = job.sessionLevelData?.lastNuxProduct?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    offline_id = job.sessionLevelData?.offlineId,
                    path_identifier = job.sessionLevelData?.rankingCategoryPathIdentifier,
                    query = job.sessionLevelData?.query,
                    query_real_time_DCRFV0_embedding = job.sessionLevelData?.queryRealTimeDCRFV0Embedding,
                    query_real_time_MLRV3_embedding = job.sessionLevelData?.queryRealTimeMLRV3Embedding,
                    query_real_time_MLRV4_embedding = job.sessionLevelData?.queryRealTimeMLRV4Embedding,
                    query_real_time_QRPV1_embedding = job.sessionLevelData?.queryRealTimeQRPV1Embedding,
                    query_real_time_vision_V1_embedding = job.sessionLevelData?.queryRealTimeVisionV1Embedding,
                    retailer_board_product_set = job.sessionLevelData?.retailerBoardProductSet?.toStringList(),
                    retailer_cart_product_set = job.sessionLevelData?.retailerCartProductSet?.toStringList(),
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_country = job.sessionLevelData?.country,
                    retailer_order_product_set = job.sessionLevelData?.retailerOrderProductSet?.toStringList(),
                    retailer_prescraped_store_type_with_style_quiz_fallback =
                    job.sessionLevelData?.retailerClosestFaireStoreType ?: job.sessionLevelData?.retailerStoreType,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    retailer_visit_product_set = job.sessionLevelData?.retailerVisitProductSet?.toStringList(),
                    store_type = job.sessionLevelData?.retailerStoreType,
                    google_store_type = job.sessionLevelData?.retailerToken?.let {
                        googleStoreTypeFetcher.getGoogleStoreType(it.toToken())
                    },
                    surface = surface,
                    surface_name = surfaceNameFromSource,
                    source = surface,
                    items = rankingProducts.map { rankingProduct ->
                        val brand = inferencePipelineJobBrands[rankingProduct.brandToken]

                        ConsolidatedRankerDLV0Caller.RequestItem(
                            brand_minimum_order_cents = brand?.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand?.token?.id,
                            is_new_brand = brand?.isNew(clock.currentDateTime()),
                            is_new_product = rankingProduct.isNewProduct(clock.currentDateTime()),
                            max_option_wholesale_price_usd_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_category_names = taxonomyTypeToCategoryNames[rankingProduct.taxonomyTypeToken],
                            product_created_at = rankingProduct.createdAt,
                            product_description_keywords = rankingProduct.descriptionKeyWords,
                            product_max_option_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_searchable_attribute_values = rankingProduct.searchableAttributeValues.joinToString(" "),
                            product_token = rankingProduct.token.id,
                            product_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            taxonomy_type_token = rankingProduct.taxonomyTypeToken?.id,
                        )
                    },
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedRankerDLV0().safeExecute(request) { _, e -> throw e }
                }
            }

            "ConsolidatedRankerDLV1" -> {
                val categoryLevel = job.sessionLevelData?.rankingCategoryPathIdentifier?.count { it == '|' }?.plus(1)
                val fdBrandCategories = job.sessionLevelData?.retailerTop10FdBrandsPathIdentifiers
                    ?.filter { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                    ?.let { StringList(it) }
                val entryPointProductPathIdentifier = job.sessionLevelData?.entryPointProductPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                val entryPointBrandPathIdentifier = job.sessionLevelData?.entryPointBrandPathIdentifiers
                    ?.firstOrNull { pathIdentifier -> pathIdentifier.count { it == '|' } + 1 == categoryLevel }
                // sourceName comes from job (settings-based) or configVars (backwards compatibility)
                val surfaceNameFromSource = job.sourceName ?: sourceName
                val surface = inferenceSurfaceForRankingSource(surfaceNameFromSource)
                val request = ConsolidatedRankerDLV1Caller.createRequest(
                    request_id = job.requestId,
                    use_new_brand_fallback = false,
                    use_new_brand_new_product_fallback = false,
                    use_predicted_rp_embedding_as_fallback = false,
                    retailer_rp_predicted_gnn_embedding = null,
                    promoted_type = "SHADOW_TEST",
                    current_created_at = clock.currentTimeMillis(),
                    is_logged_in_metric_label = job.sessionLevelData?.retailerToken != null,
                    surface_metric_label = surface,
                    inference_mode = "SHADOW_TEST",
                    identifier_type = "product",
                    current_product_description = job.sessionLevelData?.currentProduct?.description,
                    current_product_max_option_wholesale_price_usd_cents = job.sessionLevelData?.currentProduct
                        ?.maxOptionWholesalePriceUsdCents
                        ?.toDouble(),
                    current_product_name = job.sessionLevelData?.currentProduct?.name,
                    current_product_taxonomy_type_name = job.sessionLevelData?.currentProduct?.taxonomyTypeName,
                    current_product_taxonomy_type_token = job.sessionLevelData?.currentProduct?.taxonomyTypeToken?.id,
                    current_product_token = job.sessionLevelData?.currentProduct?.token?.id,
                    entry_point_brand_path_identifier = entryPointBrandPathIdentifier,
                    entry_point_product_path_identifier = entryPointProductPathIdentifier,
                    entry_point_brand_token = job.sessionLevelData?.entryPointBrandToken?.id,
                    entry_point_product_token = job.sessionLevelData?.entryPointProductToken?.id,
                    entry_point_query = job.sessionLevelData?.entryPointQuery,
                    fd_brand_path_identifiers = fdBrandCategories,
                    fd_brand_tokens = job.sessionLevelData?.retailerTop10FdBrands?.toStringList(),
                    is_retailer_logged_out = job.sessionLevelData?.retailerToken == null,
                    last_nux_product_description = job.sessionLevelData?.lastNuxProduct?.description,
                    last_nux_product_max_option_wholesale_price_usd_cents =
                    job.sessionLevelData?.lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
                    last_nux_product_name = job.sessionLevelData?.lastNuxProduct?.name,
                    last_nux_product_taxonomy_type_name = job.sessionLevelData?.lastNuxProduct?.taxonomyTypeName,
                    last_nux_product_token = job.sessionLevelData?.lastNuxProduct?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    offline_id = job.sessionLevelData?.offlineId,
                    path_identifier = job.sessionLevelData?.rankingCategoryPathIdentifier,
                    query = job.sessionLevelData?.query,
                    query_real_time_MLRV3_embedding = job.sessionLevelData?.queryRealTimeMLRV3Embedding,
                    query_real_time_MLRV5_embedding = job.sessionLevelData?.queryRealTimeMLRV5Embedding,
                    query_real_time_QRPV1_embedding = job.sessionLevelData?.queryRealTimeQRPV1Embedding,
                    query_real_time_vision_V1_embedding = job.sessionLevelData?.queryRealTimeVisionV1Embedding,
                    retailer_board_product_set = job.sessionLevelData?.retailerBoardProductSet?.toStringList(),
                    retailer_cart_product_set = job.sessionLevelData?.retailerCartProductSet?.toStringList(),
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_country = job.sessionLevelData?.country,
                    retailer_order_product_set = job.sessionLevelData?.retailerOrderProductSet?.toStringList(),
                    retailer_prescraped_store_type_with_style_quiz_fallback =
                    job.sessionLevelData?.retailerClosestFaireStoreType ?: job.sessionLevelData?.retailerStoreType,
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    retailer_visit_product_set = job.sessionLevelData?.retailerVisitProductSet?.toStringList(),
                    store_type = job.sessionLevelData?.retailerStoreType,
                    google_store_type = job.sessionLevelData?.retailerToken?.let {
                        googleStoreTypeFetcher.getGoogleStoreType(it.toToken())
                    },
                    surface = surface,
                    surface_name = surfaceNameFromSource,
                    source = surface,
                    items = rankingProducts.map { rankingProduct ->
                        val brand = inferencePipelineJobBrands[rankingProduct.brandToken]

                        ConsolidatedRankerDLV1Caller.RequestItem(
                            brand_minimum_order_cents = brand?.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand?.token?.id,
                            is_new_brand = brand?.isNew(clock.currentDateTime()),
                            is_new_product = rankingProduct.isNewProduct(clock.currentDateTime()),
                            max_option_wholesale_price_usd_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_created_at = rankingProduct.createdAt,
                            product_max_option_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_token = rankingProduct.token.id,
                            product_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            taxonomy_type_token = rankingProduct.taxonomyTypeToken?.id,
                        )
                    },
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedRankerDLV1().safeExecute(request) { _, e -> throw e }
                }
            }

            "ConsolidatedRankerDLV2" -> {
                val surfaceNameFromSource = job.sourceName ?: sourceName
                val surface = inferenceSurfaceForRankingSource(surfaceNameFromSource)
                val retailerToken = job.sessionLevelData?.retailerToken?.toToken<RETAILER>()
                val firstOrderAt = retailerToken
                    ?.let { layoutEntitiesProvider.getLayoutRetailer(it) }
                    ?.firstOrderAtMillis
                    ?.toDateTime()
                val isNuxRetailer = RetailerNuxStatusResolver.isNuxRetailer(firstOrderAt, clock.currentDateTime())
                val retailerNuxTokenLists = retailerToken
                    ?.let { retailerNuxTokenListsFetcher.fetch(it) }
                    ?: RetailerNuxTokenLists.EMPTY
                val request = ConsolidatedRankerDLV2Caller.createRequest(
                    request_id = job.requestId,
                    use_new_brand_fallback = false,
                    use_new_brand_new_product_fallback = false,
                    use_predicted_rp_embedding_as_fallback = false,
                    retailer_rp_predicted_gnn_embedding = null,
                    promoted_type = "SHADOW_TEST",
                    current_created_at = clock.currentTimeMillis(),
                    is_logged_in_metric_label = retailerToken != null,
                    surface_metric_label = surface,
                    inference_mode = "SHADOW_TEST",
                    identifier_type = "product",
                    continent = job.sessionLevelData?.retailerContinent,
                    country = job.sessionLevelData?.country,
                    current_product_description = job.sessionLevelData?.currentProduct?.description,
                    current_product_max_option_wholesale_price_usd_cents = job.sessionLevelData?.currentProduct
                        ?.maxOptionWholesalePriceUsdCents
                        ?.toDouble(),
                    current_product_name = job.sessionLevelData?.currentProduct?.name,
                    current_product_taxonomy_type_name = job.sessionLevelData?.currentProduct?.taxonomyTypeName,
                    current_product_taxonomy_type_token = job.sessionLevelData?.currentProduct?.taxonomyTypeToken?.id,
                    current_product_token = job.sessionLevelData?.currentProduct?.token?.id,
                    entry_point_brand_token = job.sessionLevelData?.entryPointBrandToken?.id,
                    entry_point_product_token = job.sessionLevelData?.entryPointProductToken?.id,
                    entry_point_query = job.sessionLevelData?.entryPointQuery,
                    fd_brand_tokens = job.sessionLevelData?.retailerTop10FdBrands?.toStringList(),
                    is_nux_retailer = if (isNuxRetailer) 1.0 else 0.0,
                    is_retailer_logged_out = retailerToken == null,
                    last_nux_product_description = job.sessionLevelData?.lastNuxProduct?.description,
                    last_nux_product_max_option_wholesale_price_usd_cents =
                    job.sessionLevelData?.lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
                    last_nux_product_name = job.sessionLevelData?.lastNuxProduct?.name,
                    last_nux_product_taxonomy_type_name = job.sessionLevelData?.lastNuxProduct?.taxonomyTypeName,
                    last_nux_product_token = job.sessionLevelData?.lastNuxProduct?.token?.id,
                    last_nux_query = job.sessionLevelData?.lastNuxQuery,
                    offline_id = job.sessionLevelData?.offlineId,
                    query = job.sessionLevelData?.query,
                    query_real_time_MLRV3_embedding = job.sessionLevelData?.queryRealTimeMLRV3Embedding,
                    query_real_time_MLRV5_embedding = job.sessionLevelData?.queryRealTimeMLRV5Embedding,
                    query_real_time_QRPV1_embedding = job.sessionLevelData?.queryRealTimeQRPV1Embedding,
                    query_real_time_vision_V1_embedding = job.sessionLevelData?.queryRealTimeVisionV1Embedding,
                    retailer_cart_product_set = job.sessionLevelData?.retailerCartProductSet?.toStringList(),
                    retailer_continent = job.sessionLevelData?.retailerContinent,
                    retailer_country = job.sessionLevelData?.country,
                    retailer_nux_brand_tokens = StringList(retailerNuxTokenLists.brandTokens),
                    retailer_nux_product_tokens = StringList(retailerNuxTokenLists.productTokens),
                    retailer_prescraped_store_type_with_style_quiz_fallback =
                    job.sessionLevelData?.retailerClosestFaireStoreType ?: job.sessionLevelData?.retailerStoreType,
                    retailer_style_quiz_store_type_as_google_store_type =
                    job.sessionLevelData?.retailerStoreType?.lowercase(),
                    retailer_token = job.sessionLevelData?.retailerToken,
                    retailer_tradezone = job.sessionLevelData?.country?.let { FeatureIdentifierUtil.generateTradezone(it) },
                    retailer_visit_product_set = job.sessionLevelData?.retailerVisitProductSet?.toStringList(),
                    store_type = job.sessionLevelData?.retailerStoreType,
                    google_store_type = retailerToken?.let { googleStoreTypeFetcher.getGoogleStoreType(it, useNewTable = true) },
                    surface = surface,
                    surface_name = surfaceNameFromSource,
                    source = surface,
                    items = rankingProducts.map { rankingProduct ->
                        val brand = inferencePipelineJobBrands[rankingProduct.brandToken]
                        val retrievalSourceRank =
                            job.rankingProductTokenToDetails[rankingProduct.token]?.retrievalSourceRank ?: mapOf()

                        ConsolidatedRankerDLV2Caller.RequestItem(
                            brand_minimum_order_cents = brand?.firstOrderMinimumAmountCents?.toDouble(),
                            brand_token = brand?.token?.id,
                            catalog_size = brand?.activeProductsCount?.toDouble(),
                            is_new_brand = brand?.isNew(clock.currentDateTime()),
                            is_new_product = rankingProduct.isNewProduct(clock.currentDateTime()),
                            max_option_wholesale_price_usd_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_created_at = rankingProduct.createdAt,
                            product_max_option_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            product_retrieval_source_rank_agg_borda_count_max1000 = RETRIEVAL_SOURCE_RANK_BORDA_COUNT_LIST
                                .calculateProductRetrievalSourceRankAggBordaCountMax1000(retrievalSourceRank),
                            product_retrieval_source_rank_agg_min = RETRIEVAL_SOURCE_RANK_AGGREGATION_LIST
                                .calculateProductRetrievalSourceRankAggMin(retrievalSourceRank),
                            product_token = rankingProduct.token.id,
                            product_wholesale_price_cents = rankingProduct.maxOptionWholesalePriceUsdCents?.toDouble(),
                            taxonomy_type_token = rankingProduct.taxonomyTypeToken?.id,
                        )
                    },
                )

                measureTimeMillis {
                    inferencePipelineServiceClient.ConsolidatedRankerDLV2().safeExecute(request) { _, e -> throw e }
                }
            }

            else -> null
        }

        if (elapsedTimeMillis != null) {
            TestInferencePipelineMetric.record(
                elapsedTimeMillis,
                TestInferencePipelineMetric.Labels.PIPELINE_NAME.withValue(pipelineName),
            )
        }
        return JobRun.done()
    }

    private fun resolveBrandRankerShadowInputs(
        job: TestInferencePipelineJob,
        inferencePipelineJobBrands: Map<Token<BRAND>, InferencePipelineJobBrand>,
    ): BrandRankerShadowInputs {
        val retailerIpAddressLatLong = job.sessionLevelData?.ipAddress?.let {
            geoIpProvider.getLatLongFromIpAddress(it)
        }
        val brandTokensToPostalInformation = brandShippingCostPostalInformationDataProvider
            .get(inferencePipelineJobBrands.keys)
        val brandTokenToCountryAndPostalCode = inferencePipelineJobBrands.mapValues { (_, brand) ->
            getGlobalBrandCountryAndPostalCodes(
                brand,
                brandTokensToPostalInformation,
            )
        }

        val retailerGlobalCountryAndPostalCode = getGlobalRetailerCountryAndPostalCodes(
            job.sessionLevelData?.bestAddress,
        )

        val globalCountryAndPostalCodes = brandTokenToCountryAndPostalCode.values.filterNotNull() +
            listOfNotNull(retailerGlobalCountryAndPostalCode)

        val countryAndPostalCodeToCoordinatesMap = globalPostalCodes.batchGetLatLong(globalCountryAndPostalCodes)

        val retailerCoordinates = countryAndPostalCodeToCoordinatesMap[retailerGlobalCountryAndPostalCode]
            ?: job.sessionLevelData?.bestAddress?.latLong

        val brandToCoordinatesLookup = brandTokenToCountryAndPostalCode
            .mapValues { (_, countryAndPostalCode) ->
                countryAndPostalCodeToCoordinatesMap[countryAndPostalCode]
            }
            .filterNotNullValues()

        return BrandRankerShadowInputs(
            retailerIpAddressLatLong = retailerIpAddressLatLong,
            retailerCoordinates = retailerCoordinates,
            brandToCoordinatesLookup = brandToCoordinatesLookup,
        )
    }

    private fun getGlobalBrandCountryAndPostalCodes(
        brand: InferencePipelineJobBrand,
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
        val retailerCountry = retailerAddress?.country ?: retailerAddress?.state?.country() ?: return null
        val retailerPostalCode = retailerAddress?.postalCode ?: return null
        val parsedRetailerPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = retailerCountry,
            postalCode = retailerPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(retailerCountry, parsedRetailerPostalCodes)
    }
}

private data class BrandRankerShadowInputs(
    val retailerIpAddressLatLong: LatLong?,
    val retailerCoordinates: LatLong?,
    val brandToCoordinatesLookup: Map<Token<BRAND>, LatLong>,
)

data class InferencePipelineJobBrand(
    val token: Token<BRAND>,
    val name: String,
    val basedInCountry: String?,
    val basedInState: String?,
    val firstActiveAt: Long?,
    val firstOrderMinimumAmountCents: Long?,
    val primaryCategory: PrimaryCategory?,
    val activeProductsCount: Long?,
) {
    val country: Country?
        get() = basedInCountry?.let { Country.from(it) }

    val state: LegacyStateOrProvince?
        get() = basedInState?.let { LegacyStateOrProvince.from(it) }

    fun isNew(now: DateTime): Boolean {
        return firstActiveAt != null && DateTime(firstActiveAt).isAfter(now.minusDays(30))
    }
}

private fun Collection<Token<*>>.toStringList(): StringList {
    return StringList(this.map { it.id })
}

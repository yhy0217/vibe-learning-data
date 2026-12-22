package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.brand.BrandAttributeHelpers
import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.common.mapNotNullToSet
import com.faire.core.http.safeExecute
import com.faire.core.machine_learning.xgboost.XGBoostModel.ProductRankingModelConfig.SAGEMAKER_CONSOLIDATED_RANKER_2
import com.faire.core.time.Clock
import com.faire.inference.generated.callers.ConsolidatedRankerV2Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.StringList
import com.faire.proto.inference.offline_features.OfflineFloatArrayFeatureName
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.RankingProduct
import com.faire.ranking.isNewProduct
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.context.CurrentProductContext
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.ranking.systems.inferenceSurfaceForRankingSource
import com.faire.search.ranking.systems.productbased.common.ProductBasedFeaturesContext
import com.faire.search.ranking.systems.productbased.common.ProductRankingContext
import com.faire.search.ranking.systems.productbased.common.userinteraction.ProductBasedUserInteractionFeaturesContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

class LayoutInferenceConsolidatedRankerV2ScoringModel<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>(
    private val context: ProductRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val clock: Clock,
    private val taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val promotedType: String,
    private val isLoggedInMetricLabel: Boolean,
    private val surfaceMetricLabel: String,
) : LayoutInferenceCandidateScoringModel<RankingProduct>()
    where FEATURES_CONTEXT : ProductBasedFeaturesContext,
          USER_INTERACTION_CONTEXT : ProductBasedUserInteractionFeaturesContext {
    override fun getName(): String {
        val modelFilenamePrefix = SAGEMAKER_CONSOLIDATED_RANKER_2.modelConfig.modelFilenamePrefix!!
        return "$modelFilenamePrefix:$modelFilenamePrefix"
    }

    override fun scoreCandidates(candidates: List<RankingProduct>): List<ModelCandidateScore> {
        val lastNuxProduct = context.getNUXFeaturesContext()?.currentProduct
        val brands = layoutEntitiesProvider
            .getLayoutBrandsByToken(candidates.map { it.brandToken })

        val taxonomyTypeToCategoryNames = taxonomyTypeCategoryFetcher
            .getCategoryDisplayNamesForTaxonomyTypeIds(
                candidates
                    .asSequence()
                    .mapNotNullToSet { it.taxonomyTypeToken },
            )
            .mapValues { it.value.joinToString(" ") }

        val rankingSession = context.getFeaturesContext().rankingSessionData
        val pathIdentifier = context.getFeaturesContext().category?.pathIdentifier
        val categoryLevel = pathIdentifier?.split("|")?.size
        val currentProduct = (context.getFeaturesContext() as? CurrentProductContext)?.currentProduct

        val request = ConsolidatedRankerV2Caller.createRequest(
            items = candidates.map { product ->
                val brand = brands[product.brandToken]

                ConsolidatedRankerV2Caller.RequestItem(
                    brand_minimum_order_cents = brand?.firstOrderMinimumAmount?.amountCents?.toDouble(),
                    brand_token = brand?.token,
                    is_new_brand = BrandAttributeHelpers.isNewBrand(clock.currentDateTime(), brand?.firstActiveAt),
                    is_new_product = product.isNewProduct(clock.currentDateTime()),
                    max_option_wholesale_price_usd_cents = product.maxOptionWholesalePriceUsdCents?.toDouble(),
                    product_category_names = taxonomyTypeToCategoryNames[product.taxonomyTypeToken],
                    product_created_at = product.createdAt,
                    product_description_keywords = product.descriptionKeyWords,
                    product_max_option_wholesale_price_cents = product.maxOptionWholesalePriceUsdCents?.toDouble(),
                    product_searchable_attribute_values = product.searchableAttributeValues.joinToString(" "),
                    product_token = product.token.id,
                    product_wholesale_price_cents = product.maxOptionWholesalePriceUsdCents?.toDouble(),
                    taxonomy_type_token = product.taxonomyTypeToken?.id,
                )
            },
            request_id = requestId,
            current_created_at = clock.currentTimeMillis(),
            is_logged_in_metric_label = isLoggedInMetricLabel,
            surface_metric_label = surfaceMetricLabel,

            current_product_description = currentProduct?.description,
            current_product_max_option_wholesale_price_usd_cents =
            currentProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
            current_product_name = currentProduct?.name,
            current_product_taxonomy_type_name = currentProduct?.taxonomyTypeName,
            current_product_taxonomy_type_token = currentProduct?.taxonomyTypeToken?.id,
            current_product_token = currentProduct?.token?.id,

            entry_point_brand_path_identifier =
            rankingSession.retailerEntryPointBrandPathIdentifiers.firstOrNull { it.split("|").size == categoryLevel },
            entry_point_brand_token = rankingSession.retailerEntryPointBrand?.id,
            entry_point_product_path_identifier =
            rankingSession.retailerEntryPointProductPathIdentifiers.firstOrNull { it.split("|").size == categoryLevel },
            entry_point_product_token = rankingSession.retailerEntryPointProduct?.id,
            entry_point_query = rankingSession.retailerEntryPointQuery,
            fd_brand_path_identifiers = StringList(rankingSession.retailerTop10FdBrandsPathIdentifiers),
            fd_brand_tokens = StringList(rankingSession.retailerTop10FdBrands.map { it.id }),
            is_retailer_logged_out = rankingSession.retailerToken == null,
            last_nux_product_description = lastNuxProduct?.description,
            last_nux_product_max_option_wholesale_price_usd_cents =
            lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
            last_nux_product_name = lastNuxProduct?.name,
            last_nux_product_taxonomy_type_name = lastNuxProduct?.taxonomyTypeName,
            last_nux_product_token = lastNuxProduct?.token?.id,
            last_nux_query = context.getNUXFeaturesContext()?.queryProcessResults?.getNormalizedQueryText(),
            offline_id = rankingSession.offlineId?.offlineId,
            path_identifier = pathIdentifier,
            promoted_type = promotedType,
            query = rankingQuery,
            query_real_time_DCRFV0_embedding = queryRealTimeDCRFV0Embedding,
            query_real_time_MLRV3_embedding = queryRealTimeMLRV3Embedding,
            query_real_time_MLRV4_embedding = queryRealTimeMLRV4Embedding,
            query_real_time_QRPV1_embedding = queryRealTimeQRPV1Embedding,
            query_real_time_vision_V1_embedding = queryRealTimeVisionV1Embedding,
            retailer_board_product_set = StringList(rankingSession.retailerBoardProductSet.map { it.id }),
            retailer_cart_product_set = StringList(rankingSession.retailerCartProductSet.map { it.id }),
            retailer_continent = retailerContinent,
            retailer_country = retailerCountry,
            retailer_order_product_set = StringList(rankingSession.retailerOrderProductSet.map { it.id }),
            retailer_prescraped_store_type_with_style_quiz_fallback = retailerPrescrapedStoreType ?: retailerStoreType,
            retailer_token = rankingSession.retailerToken?.id,
            retailer_tradezone = retailerTradezone,
            retailer_visit_product_set = StringList(rankingSession.retailerVisitProductSet.map { it.id }),
            store_type = retailerStoreType,
            surface = surface,
            identifier_type = null,
            source = null,
        )

        val response = inferencePipelineServiceClient.ConsolidatedRankerV2().safeExecute(request) { _, _ ->
            InferencePipelineResponse()
        }

        val featuresByProductToken = response.itemFeatures.associateBy { it.features["product_token"]?.stringValue }

        return candidates.map { candidate ->
            val features = featuresByProductToken[candidate.token.id]
            val rawPredictionScore = features?.features?.get("prediction_score")?.doubleValue ?: Double.NEGATIVE_INFINITY
            val predictionScore = ModelCandidateScore(
                CandidateScore.Score.Known(rawPredictionScore),
                "${getName()}.prediction",
            )
            val calibratedScore = features?.features?.get("calibrated_score")?.doubleValue?.let { score ->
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
        return ConsolidatedRankerV2Caller.finalModelFeatures
    }

    // All of these fields are dependent on the context and not the candidates so we only have to compute them once
    private val requestId = checkNotNull(context.requestId) { "Must have non-null request ID to call Inference" }
    private val rankingSessionData = context.getFeaturesContext().rankingSessionData
    private val surface = inferenceSurfaceForRankingSource(context.getSource())
    private val retailerCountry = rankingSessionData.country
    private val retailerContinent = Continent.getContinentFromCountry(retailerCountry)
    private val retailerTradezone = FeatureIdentifierUtil.generateTradezone(retailerCountry)
    private val retailerStoreType = rankingSessionData.retailerStyleQuizStoreType
    private val rankingQuery = context.getFeaturesContext().queryProcessResults?.getNormalizedQueryText()
    private val queryRealTimeDCRFV0Embedding = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DCRF_V0_EMBEDDING)
        ?.get()
    private val queryRealTimeMLRV3Embedding = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V3_EMBEDDING)
        ?.get()
    private val queryRealTimeMLRV4Embedding = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V4_EMBEDDING)
        ?.get()
    private val queryRealTimeQRPV1Embedding = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_QRP_V1_EMBEDDING)
        ?.get()
    private val queryRealTimeVisionV1Embedding = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_VISION_V1_EMBEDDING)
        ?.get()

    private val retailerPrescrapedStoreType = rankingSessionData.retailerClosestFaireStoreType

    @Singleton
    class Factory @Inject internal constructor(
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val clock: Clock,
        private val taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher,
    ) {
        fun <FEATURES_CONTEXT, USER_INTERACTION_CONTEXT> create(
            context: ProductRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
            promotedType: String,
            isLoggedInMetricLabel: Boolean,
            surfaceMetricLabel: String,
        ): LayoutInferenceCandidateScoringModel<RankingProduct>
            where FEATURES_CONTEXT : ProductBasedFeaturesContext,
                  USER_INTERACTION_CONTEXT : ProductBasedUserInteractionFeaturesContext {
            return LayoutInferenceConsolidatedRankerV2ScoringModel(
                context = context,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                layoutEntitiesProvider = layoutEntitiesProvider,
                promotedType = promotedType,
                clock = clock,
                taxonomyTypeCategoryFetcher = taxonomyTypeCategoryFetcher,
                isLoggedInMetricLabel = isLoggedInMetricLabel,
                surfaceMetricLabel = surfaceMetricLabel,
            )
        }
    }
}

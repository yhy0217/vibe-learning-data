package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.brand.BrandAttributeHelpers
import com.faire.core.http.safeExecute
import com.faire.core.machine_learning.xgboost.XGBoostModel.ProductRankingModelConfig.SAGEMAKER_CONSOLIDATED_RANKER_DL_V1
import com.faire.core.time.Clock
import com.faire.inference.generated.callers.ConsolidatedRankerDLV1Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.StringList
import com.faire.proto.inference.offline_features.OfflineFloatArrayFeatureName
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferenceMode.INFERENCE
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.RankingProduct
import com.faire.ranking.calibration.CalibrationHelper
import com.faire.ranking.isNewProduct
import com.faire.retailers.RetailerGoogleStoreTypeFetcher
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
import org.jetbrains.annotations.VisibleForTesting

class LayoutInferenceConsolidatedRankerDLV1ScoringModel<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>(
    private val context: ProductRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val clock: Clock,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val promotedType: String,
    private val isLoggedInMetricLabel: Boolean,
    private val surfaceMetricLabel: String,
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
) : LayoutInferenceCandidateScoringModel<RankingProduct>()
    where FEATURES_CONTEXT : ProductBasedFeaturesContext,
          USER_INTERACTION_CONTEXT : ProductBasedUserInteractionFeaturesContext {

    override fun getName(): String {
        return getModelName()
    }

    override fun scoreCandidates(candidates: List<RankingProduct>): List<ModelCandidateScore> {
        val lastNuxProduct = context.getNUXFeaturesContext()?.currentProduct
        val brands = layoutEntitiesProvider
            .getLayoutBrandsByToken(candidates.map { it.brandToken })

        val pathIdentifier = context.getFeaturesContext().category?.pathIdentifier
        val categoryLevel = pathIdentifier?.split("|")?.size
        val currentProduct = (context.getFeaturesContext() as? CurrentProductContext)?.currentProduct

        val request = ConsolidatedRankerDLV1Caller.createRequest(
            use_new_brand_fallback = false,
            use_new_brand_new_product_fallback = false,
            use_predicted_rp_embedding_as_fallback = false,
            retailer_rp_predicted_gnn_embedding = null,
            items = candidates.map { product ->
                val brand = brands[product.brandToken]

                ConsolidatedRankerDLV1Caller.RequestItem(
                    brand_minimum_order_cents = brand?.firstOrderMinimumAmount?.amountCents?.toDouble(),
                    brand_token = brand?.token,
                    is_new_brand = BrandAttributeHelpers.isNewBrand(clock.currentDateTime(), brand?.firstActiveAt),
                    is_new_product = product.isNewProduct(clock.currentDateTime()),
                    max_option_wholesale_price_usd_cents = product.maxOptionWholesalePriceUsdCents?.toDouble(),
                    product_created_at = product.createdAt,
                    product_max_option_wholesale_price_cents = product.maxOptionWholesalePriceUsdCents?.toDouble(),
                    product_token = product.token.id,
                    product_wholesale_price_cents = product.maxOptionWholesalePriceUsdCents?.toDouble(),
                    taxonomy_type_token = product.taxonomyTypeToken?.id,
                )
            },
            request_id = requestId,
            current_created_at = clock.currentTimeMillis(),
            is_logged_in_metric_label = isLoggedInMetricLabel,
            surface_metric_label = surfaceMetricLabel,
            inference_mode = INFERENCE.name,
            identifier_type = "product",

            current_product_description = currentProduct?.description,
            current_product_max_option_wholesale_price_usd_cents = currentProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
            current_product_name = currentProduct?.name,
            current_product_taxonomy_type_name = currentProduct?.taxonomyTypeName,
            current_product_taxonomy_type_token = currentProduct?.taxonomyTypeToken?.id,
            current_product_token = currentProduct?.token?.id,

            entry_point_brand_path_identifier =
            rankingSessionData.retailerEntryPointBrandPathIdentifiers.firstOrNull { it.split("|").size == categoryLevel },
            entry_point_brand_token = rankingSessionData.retailerEntryPointBrand?.id,
            entry_point_product_path_identifier =
            rankingSessionData.retailerEntryPointProductPathIdentifiers.firstOrNull { it.split("|").size == categoryLevel },
            entry_point_product_token = rankingSessionData.retailerEntryPointProduct?.id,
            entry_point_query = rankingSessionData.retailerEntryPointQuery,
            fd_brand_path_identifiers = StringList(rankingSessionData.retailerTop10FdBrandsPathIdentifiers),
            fd_brand_tokens = StringList(rankingSessionData.retailerTop10FdBrands.map { it.id }),
            is_retailer_logged_out = rankingSessionData.retailerToken == null,
            last_nux_product_description = lastNuxProduct?.description,
            last_nux_product_max_option_wholesale_price_usd_cents = lastNuxProduct?.maxOptionWholesalePriceUsdCents?.toDouble(),
            last_nux_product_name = lastNuxProduct?.name,
            last_nux_product_taxonomy_type_name = lastNuxProduct?.taxonomyTypeName,
            last_nux_product_token = lastNuxProduct?.token?.id,
            last_nux_query = context.getNUXFeaturesContext()?.queryProcessResults?.getNormalizedQueryText(),
            offline_id = rankingSessionData.offlineId?.offlineId,
            path_identifier = pathIdentifier,
            promoted_type = promotedType,
            query = rankingQuery,
            query_real_time_MLRV3_embedding = queryRealTimeMLRV3Embedding,
            query_real_time_MLRV5_embedding = queryRealTimeMLRV5Embedding,
            query_real_time_QRPV1_embedding = queryRealTimeQRPV1Embedding,
            query_real_time_vision_V1_embedding = queryRealTimeVisionV1Embedding,
            retailer_board_product_set = StringList(rankingSessionData.retailerBoardProductSet.map { it.id }),
            retailer_cart_product_set = StringList(rankingSessionData.retailerCartProductSet.map { it.id }),
            retailer_continent = retailerContinent,
            retailer_country = retailerCountry,
            retailer_order_product_set = StringList(rankingSessionData.retailerOrderProductSet.map { it.id }),
            retailer_prescraped_store_type_with_style_quiz_fallback = retailerPrescrapedStoreType ?: retailerStoreType,
            retailer_token = rankingSessionData.retailerToken?.id,
            retailer_tradezone = retailerTradezone,
            retailer_visit_product_set = StringList(rankingSessionData.retailerVisitProductSet.map { it.id }),
            store_type = retailerStoreType,
            google_store_type = googleStoreType,
            surface = surface,
            surface_name = surfaceName,
            source = surface,
        )

        val response = inferencePipelineServiceClient.ConsolidatedRankerDLV1().safeExecute(request) { _, e -> throw e }

        return createdModelCandidateScoresFromInferenceResponse(candidates, response)
    }

    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> {
        return ConsolidatedRankerDLV1Caller.finalModelFeatures
    }

    // All of these fields are dependent on the context and not the candidates so we only have to compute them once
    private val requestId = checkNotNull(context.requestId) { "Must have non-null request ID to call Inference" }
    private val rankingSessionData = context.getFeaturesContext().rankingSessionData
    private val surface = inferenceSurfaceForRankingSource(context.getSource())
    private val retailerCountry = rankingSessionData.country
    private val retailerContinent = Continent.getContinentFromCountry(retailerCountry)
    private val retailerTradezone = FeatureIdentifierUtil.generateTradezone(retailerCountry)
    private val retailerStoreType = rankingSessionData.retailerStyleQuizStoreType
    private val retailerPrescrapedStoreType = rankingSessionData.retailerClosestFaireStoreType
    private val googleStoreType = rankingSessionData.retailerToken?.let { googleStoreTypeFetcher.getGoogleStoreType(it) }
    private val surfaceName = context.getSource()
    private val rankingQuery = context.getFeaturesContext().queryProcessResults?.getNormalizedQueryText()

    private val queryRealTimeMLRV3EmbeddingFuture = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V3_EMBEDDING)

    private val queryRealTimeMLRV3Embedding by lazy { queryRealTimeMLRV3EmbeddingFuture?.get() }

    private val queryRealTimeMLRV5EmbeddingFuture = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V5_EMBEDDING)

    private val queryRealTimeMLRV5Embedding by lazy { queryRealTimeMLRV5EmbeddingFuture?.get() }

    private val queryRealTimeQRPV1EmbeddingFuture = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_QRP_V1_EMBEDDING)

    private val queryRealTimeQRPV1Embedding by lazy { queryRealTimeQRPV1EmbeddingFuture?.get() }

    private val queryRealTimeVisionV1EmbeddingFuture = context.getFeaturesContext()
        .queryProcessResults
        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_VISION_V1_EMBEDDING)

    private val queryRealTimeVisionV1Embedding by lazy { queryRealTimeVisionV1EmbeddingFuture?.get() }

    companion object {
        private fun getModelName(): String {
            val modelFilenamePrefix = SAGEMAKER_CONSOLIDATED_RANKER_DL_V1.modelConfig.modelFilenamePrefix
            return "$modelFilenamePrefix:$modelFilenamePrefix"
        }

        @VisibleForTesting
        fun createdModelCandidateScoresFromInferenceResponse(
            candidates: List<RankingProduct>,
            response: InferencePipelineResponse,
        ): List<ModelCandidateScore> {
            val responseItemsByProductToken =
                ConsolidatedRankerDLV1Caller.unpackResponse(response).associateBy { it.product_token }

            return candidates.map { candidate ->
                val responseItem = responseItemsByProductToken.getValue(candidate.token)
                val predictionScore = ModelCandidateScore(
                    CandidateScore.Score.Known(responseItem.prediction_score),
                    "${getModelName()}.prediction",
                )
                val calibratedScore = responseItem.calibrated_score?.let { score ->
                    ModelCandidateScore(
                        CandidateScore.Score.Known(score),
                        "${getModelName()}.calibrated",
                        listOf(predictionScore),
                    )
                }

                val speciallyCalibratedScores = responseItem.specially_calibrated_scores.mapKeys { entry ->
                    CalibrationHelper.addModelNamePrefix(
                        getModelName(),
                        entry.key,
                    )
                }

                addSpecializedCalibratedPredictions(
                    modelCandidateScore = calibratedScore ?: predictionScore,
                    specializedCalibrationPredictions = speciallyCalibratedScores,
                )
            }
        }

        // Clones the model candidate score and adds the specialized calibration predictions
        private fun addSpecializedCalibratedPredictions(
            modelCandidateScore: ModelCandidateScore,
            specializedCalibrationPredictions: Map<String, Double>,
        ): ModelCandidateScore {
            return ModelCandidateScore(
                typedScore = modelCandidateScore.getTypedScore(),
                modelName = modelCandidateScore.getName(),
                subModelScores = modelCandidateScore.getSubModelScores(),
                calibratedPredictions = specializedCalibrationPredictions,
            )
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val clock: Clock,
        private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
    ) {
        fun <FEATURES_CONTEXT, USER_INTERACTION_CONTEXT> create(
            context: ProductRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
            promotedType: String,
            isLoggedInMetricLabel: Boolean,
            surfaceMetricLabel: String,
        ): LayoutInferenceCandidateScoringModel<RankingProduct>
            where FEATURES_CONTEXT : ProductBasedFeaturesContext,
                  USER_INTERACTION_CONTEXT : ProductBasedUserInteractionFeaturesContext {
            return LayoutInferenceConsolidatedRankerDLV1ScoringModel(
                context = context,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                layoutEntitiesProvider = layoutEntitiesProvider,
                promotedType = promotedType,
                clock = clock,
                isLoggedInMetricLabel = isLoggedInMetricLabel,
                surfaceMetricLabel = surfaceMetricLabel,
                googleStoreTypeFetcher = googleStoreTypeFetcher,
            )
        }
    }
}

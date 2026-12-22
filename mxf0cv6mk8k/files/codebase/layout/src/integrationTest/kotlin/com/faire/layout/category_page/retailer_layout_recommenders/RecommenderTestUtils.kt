package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Product
import com.faire.ranking.models.BrandRecommendationScorer.RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import jakarta.inject.Inject

private const val RANKER_RETAILER_BRAND_EMBEDDING_NAME = "retailer_rb_pytorch_embedding_v3"
private const val RANKER_RETAILER_PRODUCT_EMBEDDING_NAME_V2 = "retailer_rp_deep_fm_embedding_v2"
private const val RANKER_BRAND_EMBEDDING_NAME = "brand_rb_pytorch_embedding_v3"
private const val RANKER_PRODUCT_MULTI_TOWER_EMBEDDING_V1 = "product_multi_tower_embedding_v1"
private const val RETAILER_MULTI_TOWER_EMBEDDING_V1 = "retailer_multi_tower_embedding_v1"
private const val BRAND_MULTI_TOWER_EMBEDDING_V2 = "brand_multi_tower_embedding_v2"
private val DUMMY_FEATURE = mapOf("some_feature" to 5.0)

/**
 * Utilities for recommender integration tests (mirrors monolith backend-layout RecommenderTestUtils).
 */
internal class RecommenderTestUtils @Inject internal constructor(
    private val featureHelper: LayoutRankingFeaturesHelper,
    private val inferencePipelineServiceClient: FakeInferencePipelineServiceClient,
) {
    fun setUpRetailerAndBrandRankerFeatures(
        retailer: RetailerUserTester,
        brandTokens: List<String>,
        shouldShowReversedOutput: Boolean? = false,
        defaultSimilarityIndex: Int? = 2,
    ) {
        setUpRankerFeaturesForRetailer(retailer)
        setUpRankerFeaturesForBrands(brandTokens, shouldShowReversedOutput, defaultSimilarityIndex)
    }

    fun setUpRankerFeaturesForRetailer(
        retailer: RetailerUserTester,
        rankerRetailerBrandEmbeddingName: String = RANKER_RETAILER_BRAND_EMBEDDING_NAME,
        rankerRetailerProductEmbeddingName: String = RANKER_RETAILER_PRODUCT_EMBEDDING_NAME_V2,
        multiTowerV2RetailerEmbeddingName: String = RETAILER_MULTI_TOWER_EMBEDDING_V1,
    ) {
        featureHelper.deleteFeatureStoreTable()
        val retailerEmbedding = mapOf(
            rankerRetailerBrandEmbeddingName to floatArrayOf(1f, 1f, 1f),
            rankerRetailerProductEmbeddingName to floatArrayOf(1f, 1f, 1f),
            multiTowerV2RetailerEmbeddingName to floatArrayOf(1f, 1f, 1f),
        )
        val retailerFeature = featureHelper.constructRetailerFeatures(
            retailer.token.id,
            DUMMY_FEATURE,
            retailerEmbedding,
        )
        featureHelper.insertFeaturesIntoFeatureStore(retailerFeature)
    }

    private fun setUpRankerFeaturesForBrands(
        brandTokens: List<String>,
        shouldShowReversedOutput: Boolean? = false,
        defaultSimilarityIndex: Int? = 2,
    ) {
        val brandEmbeddingsList = (1..brandTokens.size).map { index ->
            if (shouldShowReversedOutput == true) {
                floatArrayOf(1f, 1f, index / brandTokens.size.toFloat())
            } else {
                floatArrayOf(1f, 1f, 1 - index / brandTokens.size.toFloat())
            }
        }
        for ((idx, brandToken) in brandTokens.withIndex()) {
            if (idx != defaultSimilarityIndex) {
                val brandEmbedding = mapOf(
                    RANKER_BRAND_EMBEDDING_NAME to brandEmbeddingsList[idx],
                    BRAND_MULTI_TOWER_EMBEDDING_V2 to brandEmbeddingsList[idx],
                )
                val brandFeature = featureHelper.constructBrandFeatures(brandToken, DUMMY_FEATURE, brandEmbedding)
                featureHelper.insertFeaturesIntoFeatureStore(brandFeature)
            }
        }

        val typedBrandTokens = brandTokens.map { it.toToken<BRAND>() }.toMutableList()
        if (defaultSimilarityIndex != null && typedBrandTokens.size > defaultSimilarityIndex) {
            typedBrandTokens.removeAt(defaultSimilarityIndex)
        }
        if (shouldShowReversedOutput == true) {
            typedBrandTokens.reverse()
        }
        inferencePipelineServiceClient.setPytorchRetailerBrandCosineSimilarityFeaturesByIdentifier(
            RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK.finalModelFeatureName,
            typedBrandTokens,
        )
    }

    fun setUpRankerFeaturesForProducts(
        products: List<Product>,
        shouldShowReversedOutput: Boolean? = false,
        defaultSimilarityIndex: Int? = 4,
        rankerProductEmbeddingName: String = RANKER_PRODUCT_MULTI_TOWER_EMBEDDING_V1,
    ) {
        val productEmbeddingList = (1..products.size).map { index ->
            if (shouldShowReversedOutput == true) {
                floatArrayOf(1f, 1f, index / products.size.toFloat())
            } else {
                floatArrayOf(1f, 1f, 1 - index / products.size.toFloat())
            }
        }
        for ((idx, product) in products.withIndex()) {
            if (idx != defaultSimilarityIndex) {
                val productEmbedding = mapOf(rankerProductEmbeddingName to productEmbeddingList[idx])
                val productFeature = featureHelper.constructProductFeatures(product, DUMMY_FEATURE, productEmbedding)
                featureHelper.insertFeaturesIntoFeatureStore(productFeature)
            }
        }
    }
}

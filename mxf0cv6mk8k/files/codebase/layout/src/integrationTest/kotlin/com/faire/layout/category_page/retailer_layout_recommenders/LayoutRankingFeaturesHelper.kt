package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.inference.features.TestFeatureStore
import com.faire.proto.data.Features
import com.faire.proto.data.Product
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.FeaturesBuilder
import com.faire.search.ranking.features.toFeatureIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Minimal feature-store helper for layout integration tests that need ranker embeddings.
 */
@Singleton
internal class LayoutRankingFeaturesHelper @Inject constructor(
    private val featureStore: TestFeatureStore,
) {
    fun deleteFeatureStoreTable() {
        featureStore.deleteFeatureStoreData()
    }

    fun insertFeaturesIntoFeatureStore(vararg features: Features) {
        featureStore.putFeaturesForTest(features.associateBy { it.toFeatureIdentifier()!! })
    }

    fun constructRetailerFeatures(
        retailerToken: String,
        features: Map<String, Double?> = mapOf(),
        embeddings: Map<String, FloatArray> = mapOf(),
    ): Features {
        return FeaturesBuilder.buildFeatures(
            retailerToken,
            FeatureIdentifierUtil.TYPE_RETAILER,
            features,
            embeddings,
        )
    }

    fun constructBrandFeatures(
        brandToken: String,
        features: Map<String, Double?> = mapOf(),
        embeddings: Map<String, FloatArray> = mapOf(),
    ): Features {
        return FeaturesBuilder.buildFeatures(
            brandToken,
            FeatureIdentifierUtil.TYPE_BRAND,
            features,
            embeddings,
        )
    }

    fun constructProductFeatures(
        product: Product,
        features: Map<String, Double?> = mapOf(),
        embeddings: Map<String, FloatArray> = mapOf(),
    ): Features {
        return FeaturesBuilder.buildFeatures(
            product.token!!,
            FeatureIdentifierUtil.TYPE_PRODUCT,
            features,
            embeddings,
        )
    }
}

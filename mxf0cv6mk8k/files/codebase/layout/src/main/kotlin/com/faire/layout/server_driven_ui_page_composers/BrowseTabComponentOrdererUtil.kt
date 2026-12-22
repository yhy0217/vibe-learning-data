package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryTree
import com.faire.proto.data.Category
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.retailers.RetailerStoreTypeFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Ranks the C1 grids produced by `BrowseTabC1C2ComponentsProducerRecommender` by retailer
 * embedding, falling back to GMV-by-store-type ordering and finally to the recommender's original
 * order.
 *
 * Returns C1s ordered by [CategoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased]
 * when a retailer embedding exists; otherwise by store-type GMV (or recommender order if the
 * GMV table is empty for the resolved store type).
 *
 * `BrowseTabC1C2ComponentsProducerRecommender` calls [rankC1Categories] directly on its C1
 * candidates so its C1 groups are produced in the correct order from the start.
 */
@Singleton
class BrowseTabComponentOrdererUtil @Inject internal constructor(
    private val retailerStoreTypeFetcher: RetailerStoreTypeFetcher,
) {
    /**
     * Ranks C1 [candidateCategories] - used by `BrowseTabC1C2ComponentsProducerRecommender` to
     * produce its C1 groups in the correct order from the start.
     */
    fun rankC1Categories(
        candidateCategories: List<Category>,
        recommenderRetailer: RecommenderRetailer,
        navigationTree: CategoryTree,
        categoryRecommendationHelper: CategoryRecommendationHelper,
        sourceName: String,
    ): List<Category> {
        if (candidateCategories.isEmpty()) return candidateCategories

        return categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
            categories = candidateCategories,
            retailer = recommenderRetailer,
            sourceName = sourceName,
            useV2 = true,
            categoryTree = navigationTree,
            fallback = {
                rankCandidatesByStoreTypeGmv(
                    candidateCategories = candidateCategories,
                    recommenderRetailer = recommenderRetailer,
                    categoryRecommendationHelper = categoryRecommendationHelper,
                )
            },
        )
    }

    /**
     * Mirrors the GMV-based fallback used by
     * [CategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback]:
     * sort candidates by the GMV table for the retailer's store type, falling back to the
     * recommender's original tree order if the table is empty.
     */
    private fun rankCandidatesByStoreTypeGmv(
        candidateCategories: List<Category>,
        recommenderRetailer: RecommenderRetailer,
        categoryRecommendationHelper: CategoryRecommendationHelper,
    ): List<Category> {
        val storeType = retailerStoreTypeFetcher.getStoreType(recommenderRetailer.token)
            ?: CategoryGmvByStoreTypeProvider.DEFAULT_STORE_TYPE
        val gmvByPathIdentifier = categoryRecommendationHelper.getTopCategoriesByStoreType(storeType)
        if (gmvByPathIdentifier.isEmpty()) return candidateCategories

        return candidateCategories.sortedByDescending { gmvByPathIdentifier[it.pathIdentifier] ?: 0L }
    }
}

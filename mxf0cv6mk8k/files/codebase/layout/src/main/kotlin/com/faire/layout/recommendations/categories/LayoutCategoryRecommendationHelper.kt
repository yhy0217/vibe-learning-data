package com.faire.layout.recommendations.categories

import com.faire.address.Country
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.runIfNotNull
import com.faire.core.time.Clock
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ranking.RealTimeCandidateRanker
import com.faire.layout.ranking.models.HomepageCategoryScorer
import com.faire.proto.data.Category
import com.faire.ranking.RankingCategory
import com.faire.ranking.fromCategory
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import com.faire.ranking.models.RecommendationScorer
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.FeatureStoreHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver.Companion.DEFAULT_MAX_CATEGORIES
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver.Companion.DEFAULT_MIN_CATEGORIES
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver.Companion.MAX_RETAILER_CREATED_DAYS
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver.Companion.THIRD_LEVEL_CATEGORY_DEPTH
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.retailers.PreScrapedRetailerProfilesDynamoBackedDataProvider
import com.faire.retailers.RetailerOfflineIdDynamoBackedDataProvider
import com.faire.retailers.RetailerStoreTypeFetcher
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivitiesService
import com.faire.search.RecommendationSetting.MAX_CATEGORIES_TO_RANK_WITH_REALTIME_RANKER
import com.faire.settings.RankingSettingV2.SHOULD_LOG_HOMEPAGE_IMPRESSION_FEATURES
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Days

@Singleton
internal class LayoutCategoryRecommendationHelper @Inject constructor(
    private val settings: Settings,
    private val categoryTreeService: CategoryTreeService,
    private val retailerStoreTypeFetcher: RetailerStoreTypeFetcher,
    private val categoryGmvByStoreTypeProvider: CategoryGmvByStoreTypeProvider,
    private val retailerRecommendedCategoryResolver: RetailerRecommendedCategoryResolver,
    private val categoryRanker: RealTimeCandidateRanker<RankingCategory>,
    private val featureStoreHelper: FeatureStoreHelper,
    private val retailerPreSignupActivitiesService: RetailerPreSignupActivitiesService,
    private val clock: Clock,
    private val retailerOfflineIdDynamoBackedDataProvider: RetailerOfflineIdDynamoBackedDataProvider,
    private val preScrapedRetailerProfilesDynamoBackedDataProvider: PreScrapedRetailerProfilesDynamoBackedDataProvider,
    private val homepageCategoryScorerFactory: HomepageCategoryScorer.Factory,
) : CategoryRecommendationHelper {
    override fun getTopCategoriesByStoreType(storeType: String): Map<String, Long> {
        return categoryGmvByStoreTypeProvider.get(storeType)
    }

    override fun getTopC2C3CategoriesForRetailer(retailerToken: Token<RETAILER>, categoryLevel: Int): List<String> {
        TODO("Not yet implemented.")
    }

    override fun getTopC3AndUnderCategoriesForRetailerWithFallback(
        retailerToken: Token<RETAILER>,
        categoryTree: CategoryTree,
        minCategories: Int,
        maxCategories: Int,
        shouldApplyRecommendationRestrictions: Boolean,
    ): List<Category> {
        val recommendedCategories = retailerRecommendedCategoryResolver.resolveRecommendedCategoriesFromDeepestLevelToC2(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = minCategories,
            maxCategories = maxCategories,
            deepestCategoryLevelToFetch = THIRD_LEVEL_CATEGORY_DEPTH,
            shouldApplyRecommendationRestrictions = shouldApplyRecommendationRestrictions,
        )
        if (recommendedCategories.size >= minCategories) return recommendedCategories

        val distinctCategories = recommendedCategories.toMutableList()
        val storeType = retailerStoreTypeFetcher.getStoreType(retailerToken)
            ?: CategoryGmvByStoreTypeProvider.DEFAULT_STORE_TYPE
        val gmvByCategoryPathIdentifier = categoryGmvByStoreTypeProvider.get(storeType)

        retailerRecommendedCategoryResolver.addToDistinctCategories(
            distinctCategories,
            retailerRecommendedCategoryResolver.generalSecondLevelCategoriesWithUniqueNames(categoryTree)
                .sortedByDescending { gmvByCategoryPathIdentifier.getOrElse(it.pathIdentifier!!) { 0L } },
        )

        return distinctCategories.take(maxCategories)
    }

    override fun getTopCategoriesForRetailerEmbeddingBased(
        retailer: RecommenderRetailer,
        categoryLevel: Int,
        sourceName: String,
        maxCategories: Int?,
        useV2: Boolean,
        minCutoffScore: Double?,
        minCandidatesToTake: Int?,
    ): List<Category> {
        val retailerToken = retailer.token
        val categoryTree = categoryTreeService.getTree(retailerToken)

        val candidateCategories = retailerRecommendedCategoryResolver
            .getCandidateCategoriesAtTreeLevel(categoryTree, categoryLevel)
            .take(settings.get(MAX_CATEGORIES_TO_RANK_WITH_REALTIME_RANKER))

        return rankCategoriesForRetailerEmbeddingBased(
            categories = candidateCategories,
            retailer = retailer,
            sourceName = sourceName,
            useV2 = useV2,
            categoryTree = categoryTree,
            minCutoffScore = minCutoffScore,
            minCandidatesToTake = minCandidatesToTake,
            maxCategories = maxCategories,
        ) {
            getTopC3AndUnderCategoriesForRetailerWithFallback(
                retailerToken = retailer.token,
                categoryTree = categoryTree,
                minCategories = minCandidatesToTake ?: DEFAULT_MIN_CATEGORIES,
                maxCategories = maxCategories ?: DEFAULT_MAX_CATEGORIES,
                shouldApplyRecommendationRestrictions = true,
            )
        }
    }

    override fun getPreScrapedFdCategories(
        retailer: RecommenderRetailer,
        maxCategories: Int?,
    ): List<Category> {
        val offlineId = retailerOfflineIdDynamoBackedDataProvider.getRetailerOfflineId(retailer.token)
            ?: return listOf()

        val preScrapedData = preScrapedRetailerProfilesDynamoBackedDataProvider.getPreScrapedRetailerProfilesFormattedData(
            offlineId.offlineId,
        ) ?: return listOf()

        val categoryTree = categoryTreeService.getTree(retailer.token)

        return (
            preScrapedData.fdBrandC3Categories.mapNotNull { categoryTree.findCategoryByPathIdentifier(it) } +
                preScrapedData.fdBrandC2Categories.mapNotNull { categoryTree.findCategoryByPathIdentifier(it) }
            )
            .runIfNotNull(maxCategories) { take(it) }
    }

    override fun rankCategoriesForRetailerEmbeddingBased(
        categories: List<Category>,
        retailer: RecommenderRetailer,
        sourceName: String,
        useV2: Boolean,
        categoryTree: CategoryTree,
        minCutoffScore: Double?,
        minCandidatesToTake: Int?,
        maxCategories: Int?,
        fallback: () -> List<Category>,
    ): List<Category> {
        val retailerToken = retailer.token

        // If no embedding available, this ranker won't function properly. Fall back to the old way of finding top
        // categories.
        val isRetailerEmbeddingAvailable = if (useV2) {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(retailer.token, retailer.country)
        } else {
            retailerRecommendedCategoryResolver.isRetailerEmbeddingAvailable(retailerToken)
        }

        return if (!isRetailerEmbeddingAvailable) {
            fallback()
        } else {
            val shouldLogImpressionFeatures = settings.get(SHOULD_LOG_HOMEPAGE_IMPRESSION_FEATURES)

            val categoryScorer = homepageCategoryScorerFactory.create(
                requestId = ImpressionsRecorder.generateRequestId(),
                scorer = if (useV2) {
                    RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
                } else {
                    RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT
                },
                retailer = retailer,
            )

            categoryRanker
                .rankResultsAndLogImpressions(
                    sourceName = sourceName,
                    retailer = retailer,
                    candidates = categories.mapIndexed { index, category ->
                        RankingCategory.fromCategory(category, index)
                    },
                    candidatesToTake = maxCategories ?: categories.size,
                    shouldLogImpressionFeatures = shouldLogImpressionFeatures,
                    impressionsLogger = {},
                    candidateScorer = categoryScorer,
                    minCutoffScore = minCutoffScore,
                    minCandidatesToTake = minCandidatesToTake,
                )
                .map { categories[it.candidateIndex] }
        }
    }

    override fun maybeGetLoggedOutSignalCategories(
        retailerPreSignUpActivity: RetailerPreSignUpActivity,
        retailer: RecommenderRetailer,
        scorer: RecommendationScorer,
    ): List<Category> {
        val embeddingAvailable = featureStoreHelper.isRetailerEmbeddingAvailable(
            retailerToken = retailer.token,
            scorer = scorer,
        )
        val retailerCreatedWithinThreshold = retailer.createdAt?.let { createdAt ->
            Days.daysBetween(createdAt, clock.currentDateTime()).days < MAX_RETAILER_CREATED_DAYS
        } ?: false

        return if (!embeddingAvailable || retailerCreatedWithinThreshold) {
            retailerPreSignupActivitiesService.fetchLoggedOutSignalCategories(retailerPreSignUpActivity)
        } else {
            listOf()
        }
    }

    override fun isRetailerV2EmbeddingAvailable(retailerToken: Token<RETAILER>, retailerCountry: Country): Boolean {
        return retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(retailerToken, retailerCountry)
    }
}

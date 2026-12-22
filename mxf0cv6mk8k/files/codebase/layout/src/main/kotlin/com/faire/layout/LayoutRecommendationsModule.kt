package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.misk.inject.KAbstractModule
import com.faire.inference.generated.callers.BrandPageProductGridDeepLearningV0Caller
import com.faire.inference.generated.callers.BrandPageProductGridDeepLearningV1Caller
import com.faire.inference.generated.callers.ConsolidatedRankerV2Caller
import com.faire.layout.ranking.RecommendationBrandPageDeepLearningV0ProductRanker
import com.faire.layout.ranking.RecommendationBrandPageDeepLearningV1ProductRanker
import com.faire.layout.ranking.RecommendationConsolidatedV2ProductRanker
import com.faire.layout.recommendations.LayoutStyleQuizRecommendations
import com.faire.layout.recommendations.RecommendationConsolidatedV1ProductRankerContext
import com.faire.layout.recommendations.brand.fetcher.LayoutTopBrandScoreBrandFetcher
import com.faire.layout.recommendations.brand.ranker_applier.LayoutInferenceBrandRankerApplier
import com.faire.layout.recommendations.categories.LayoutCategoryRecommendationHelper
import com.faire.layout.recommendations.flash_sales.LayoutFlashSaleRetrieverDataLoader
import com.faire.layout.recommendations.product.fetcher.LayoutRecentlyViewedProductFetcher
import com.faire.layout.recommendations.product.filter_applier.LayoutBrandIncrementalityExclusionFilterApplier
import com.faire.layout.recommendations.product.filter_applier.LayoutDistinctByTaxonomyProductFilterApplier
import com.faire.layout.recommendations.product.filter_applier.LayoutOffensiveProductFilterApplier
import com.faire.layout.recommendations.product.filter_applier.LayoutProductFromOtherBrandFilterApplier
import com.faire.layout.recommendations.product.filter_applier.LayoutRetailerLocationProductFilterApplier
import com.faire.layout.recommendations.product.mapper_applier.LayoutSimilarProductWithMultimodalImageKNNMapperApplier
import com.faire.layout.recommendations.product.ranker_applier.BackendInferenceProductRankerApplier
import com.faire.layout.recommendations.product.ranker_applier.BackendRealTimeMiniBrandShopProductRankerApplier
import com.faire.layout.retailers.LayoutRedistributionChannelHiderStub
import com.faire.layout.samples.LayoutRetailerBrandSampleEligibilityCheckerDataLoader
import com.faire.layout.samples.LayoutRetailerSampleProgramEnrollmentChecker
import com.faire.orders.flash_sales.FlashSaleRetriever
import com.faire.orders.flash_sales.RealFlashSaleRetriever
import com.faire.ranking.Ranker
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.FlashSalesSearchService
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RealTrendingCategoryHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.StyleQuizRecommendations
import com.faire.recommendations.TrendingCategoryHelper
import com.faire.recommendations.brand.GenericBrandTokenRecommender
import com.faire.recommendations.brand.fetcher.RealFestiveBrandFetcher
import com.faire.recommendations.brand.filter_applier.RealActiveBrandFilterApplier
import com.faire.recommendations.brand.filter_applier.RealBrandExclusionFilterApplier
import com.faire.recommendations.brand.filter_applier.RealSampleRequestBrandFilterApplier
import com.faire.recommendations.brand.ranker_applier.RealEmbeddingBrandRankerApplier
import com.faire.recommendations.categories.GenericCategoryRecommender
import com.faire.recommendations.categories.RealEmbeddingRankedCategoryFetcher
import com.faire.recommendations.categories.RealGiftCategoryRecommendationDataFetcher
import com.faire.recommendations.categories.RealPreScrapedCategoryFetcher
import com.faire.recommendations.categories.RealPreSignupCategoryFetcher
import com.faire.recommendations.categories.RealRecentlyEngagedCategoryFetcher
import com.faire.recommendations.flash_sales.GenericFlashSaleTokenRecommender
import com.faire.recommendations.flash_sales.RealFlashSaleSearchService
import com.faire.recommendations.product.fetcher.RealCatNavSearchProductFetcher
import com.faire.recommendations.product.fetcher.RealRecentlyEngagedProductFetcher
import com.faire.recommendations.product.filter_applier.RealBrandRestrictionProductFilterApplier
import com.faire.recommendations.product.filter_applier.RealLowQualityProductFilterApplier
import com.faire.recommendations.product.filter_applier.RealSameC3CategoryProductFilterApplier
import com.faire.recommendations.product.filter_applier.RealZipCodeProtectionProductFilterApplier
import com.faire.recommendations.ranking.RecommendationBrandPageRankerContext
import com.faire.recommendations.recommenders.brand.fetcher.FestiveBrandFetcher
import com.faire.recommendations.recommenders.brand.fetcher.TopBrandScoreBrandFetcher
import com.faire.recommendations.recommenders.brand.filter_applier.ActiveBrandFilterApplier
import com.faire.recommendations.recommenders.brand.filter_applier.BrandExclusionFilterApplier
import com.faire.recommendations.recommenders.brand.filter_applier.SampleRequestBrandFilterApplier
import com.faire.recommendations.recommenders.brand.ranker_applier.EmbeddingBrandRankerApplier
import com.faire.recommendations.recommenders.brand.ranker_applier.InferenceBrandRankerApplier
import com.faire.recommendations.recommenders.category.EmbeddingRankedCategoryFetcher
import com.faire.recommendations.recommenders.category.GiftCategoryRecommendationDataFetcher
import com.faire.recommendations.recommenders.category.PreScrapedCategoryFetcher
import com.faire.recommendations.recommenders.category.PreSignupCategoryFetcher
import com.faire.recommendations.recommenders.category.RecentlyEngagedCategoryFetcher
import com.faire.recommendations.recommenders.flash_sales.FlashAndWarehouseSaleFetcher
import com.faire.recommendations.recommenders.flash_sales.RealFlashAndWarehouseSaleFetcher
import com.faire.recommendations.recommenders.product.fetcher.CatNavSearchProductFetcher
import com.faire.recommendations.recommenders.product.fetcher.RecentlyEngagedProductFetcher
import com.faire.recommendations.recommenders.product.fetcher.RecentlyViewedProductFetcher
import com.faire.recommendations.recommenders.product.filter_applier.BrandIncrementalityExclusionFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.BrandRestrictionProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.DistinctByTaxonomyProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.LowQualityProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.OffensiveProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.ProductFromOtherBrandFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.RetailerLocationProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.SameC3CategoryProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.ZipCodeProtectionProductFilterApplier
import com.faire.recommendations.recommenders.product.mapper_applier.SimilarProductWithMultimodalImageKNNMapperApplier
import com.faire.recommendations.recommenders.product.ranker_applier.InferenceProductRankerApplier
import com.faire.recommendations.recommenders.product.ranker_applier.RealTimeMiniBrandShopProductRankerApplier
import com.faire.recommendations.recommenders.search_terms.BrowseSearchTermDataFetcher
import com.faire.recommendations.search_terms.RealBrowseSearchTermDataFetcher
import com.faire.retailers.RedistributionChannelHider
import com.faire.samples.RealRetailerBrandSampleEligibilityChecker
import com.faire.samples.RetailerBrandSampleEligibilityChecker
import com.faire.samples.RetailerSampleProgramEnrollmentChecker
import com.faire.samples.SampleBrandsRecommender
import com.faire.samples.reccomendations.RealSampleBrandsRecommender
import com.faire.search.filters.brands.NewFromMakersYouLoveComparator
import com.faire.search.filters.brands.RealNewFromMakersYouLoveComparator
import com.google.inject.name.Names

object LayoutRecommendationsModule : KAbstractModule() {
    override fun configure() {
        bind<CategoryRecommendationHelper>().to<LayoutCategoryRecommendationHelper>()

        // Generic recommender factories
        bindTypeLiteral<GenericRecommender.Factory<Token<BRAND>>>().to<GenericBrandTokenRecommender.Factory>()
        bindTypeLiteral<GenericRecommender.Factory<Token<FLASH_SALE>>>().to<GenericFlashSaleTokenRecommender.Factory>()

        // Generic recommender appliers
        bindTypeLiteral<RealTimeMiniBrandShopProductRankerApplier.Factory>()
            .to<BackendRealTimeMiniBrandShopProductRankerApplier.Factory>()
        bindTypeLiteral<InferenceProductRankerApplier.Factory>()
            .to<BackendInferenceProductRankerApplier.Factory>()
        bindTypeLiteral<InferenceBrandRankerApplier.Factory>()
            .to<LayoutInferenceBrandRankerApplier.Factory>()

        // Rankers
        bindTypeLiteral<
            Ranker.Factory<
                RecommendationConsolidatedV1ProductRankerContext,
                ConsolidatedRankerV2Caller,
                Token<PRODUCT>,
                RecommenderRetailer?,
                >,
            >().to<RecommendationConsolidatedV2ProductRanker.Factory>()
        bindTypeLiteral<
            Ranker.Factory<
                RecommendationBrandPageRankerContext,
                BrandPageProductGridDeepLearningV0Caller,
                Token<PRODUCT>,
                RecommenderRetailer,
                >,
            >().to<RecommendationBrandPageDeepLearningV0ProductRanker.Factory>()
        bindTypeLiteral<
            Ranker.Factory<
                RecommendationBrandPageRankerContext,
                BrandPageProductGridDeepLearningV1Caller,
                Token<PRODUCT>,
                RecommenderRetailer,
                >,
            >().to<RecommendationBrandPageDeepLearningV1ProductRanker.Factory>()

        // Category recommender factories
        bindTypeLiteral<GenericRecommender.Factory<String>>()
            .annotatedWith(Names.named("category"))
            .to<GenericCategoryRecommender.Factory>()
        bindTypeLiteral<EmbeddingRankedCategoryFetcher.Factory>().to<RealEmbeddingRankedCategoryFetcher.Factory>()
        bindTypeLiteral<PreScrapedCategoryFetcher.Factory>().to<RealPreScrapedCategoryFetcher.Factory>()
        bindTypeLiteral<PreSignupCategoryFetcher.Factory>().to<RealPreSignupCategoryFetcher.Factory>()
        bindTypeLiteral<RecentlyEngagedCategoryFetcher.Factory>().to<RealRecentlyEngagedCategoryFetcher.Factory>()

        // TrendingCategoryHelper
        bind<TrendingCategoryHelper>().to<RealTrendingCategoryHelper>()

        // StyleQuizRecommendations
        bind<StyleQuizRecommendations>().to<LayoutStyleQuizRecommendations>()

        // ActiveBrandFilterApplier.Factory
        bindTypeLiteral<ActiveBrandFilterApplier.Factory>().to<RealActiveBrandFilterApplier.Factory>()

        // EmbeddingBrandRankerApplier.Factory
        bindTypeLiteral<EmbeddingBrandRankerApplier.Factory>().to<RealEmbeddingBrandRankerApplier.Factory>()

        // FestiveBrandFetcher.Factory
        bindTypeLiteral<FestiveBrandFetcher.Factory>().to<RealFestiveBrandFetcher.Factory>()

        // GiftCategoryRecommendationDataFetcher.Factory
        bindTypeLiteral<GiftCategoryRecommendationDataFetcher.Factory>()
            .to<RealGiftCategoryRecommendationDataFetcher.Factory>()

        // FlashAndWarehouseSaleFetcher.Factory
        bindTypeLiteral<FlashAndWarehouseSaleFetcher.Factory>().to<RealFlashAndWarehouseSaleFetcher.Factory>()

        // CatNavSearchProductFetcher.Factory
        bindTypeLiteral<CatNavSearchProductFetcher.Factory>().to<RealCatNavSearchProductFetcher.Factory>()

        // RecentlyViewedProductFetcher.Factory
        bindTypeLiteral<RecentlyViewedProductFetcher.Factory>().to<LayoutRecentlyViewedProductFetcher.Factory>()

        bindTypeLiteral<RecentlyEngagedProductFetcher.Factory>().to<RealRecentlyEngagedProductFetcher.Factory>()

        // BrandRestrictionProductFilterApplier.Factory
        bindTypeLiteral<BrandRestrictionProductFilterApplier.Factory>()
            .to<RealBrandRestrictionProductFilterApplier.Factory>()

        bindTypeLiteral<DistinctByTaxonomyProductFilterApplier.Factory>()
            .to<LayoutDistinctByTaxonomyProductFilterApplier.Factory>()

        // ZipCodeProtectionProductFilterApplier.Factory
        bindTypeLiteral<ZipCodeProtectionProductFilterApplier.Factory>()
            .to<RealZipCodeProtectionProductFilterApplier.Factory>()

        // PYML KNN pipeline appliers
        bindTypeLiteral<SimilarProductWithMultimodalImageKNNMapperApplier.Factory>()
            .to<LayoutSimilarProductWithMultimodalImageKNNMapperApplier.Factory>()
        bindTypeLiteral<ProductFromOtherBrandFilterApplier.Factory>()
            .to<LayoutProductFromOtherBrandFilterApplier.Factory>()
        bindTypeLiteral<LowQualityProductFilterApplier.Factory>()
            .to<RealLowQualityProductFilterApplier.Factory>()
        bindTypeLiteral<SameC3CategoryProductFilterApplier.Factory>()
            .to<RealSameC3CategoryProductFilterApplier.Factory>()
        bindTypeLiteral<OffensiveProductFilterApplier.Factory>()
            .to<LayoutOffensiveProductFilterApplier.Factory>()
        bindTypeLiteral<RetailerLocationProductFilterApplier.Factory>()
            .to<LayoutRetailerLocationProductFilterApplier.Factory>()
        bindTypeLiteral<BrandIncrementalityExclusionFilterApplier.Factory>()
            .to<LayoutBrandIncrementalityExclusionFilterApplier.Factory>()

        // BrowseSearchTermDataFetcher.Factory
        bindTypeLiteral<BrowseSearchTermDataFetcher.Factory>().to<RealBrowseSearchTermDataFetcher.Factory>()

        bind<FlashSaleRetriever>().to<RealFlashSaleRetriever>()
        bind<FlashSalesSearchService>().to<RealFlashSaleSearchService>()
        bind<RealFlashSaleRetriever.DataLoader>().to<LayoutFlashSaleRetrieverDataLoader>()
        bind<NewFromMakersYouLoveComparator>().to<RealNewFromMakersYouLoveComparator>()
        bind<RedistributionChannelHider>().to<LayoutRedistributionChannelHiderStub>()
        bindTypeLiteral<TopBrandScoreBrandFetcher.Factory>().to<LayoutTopBrandScoreBrandFetcher.Factory>()
        bindTypeLiteral<SampleRequestBrandFilterApplier.Factory>().to<RealSampleRequestBrandFilterApplier.Factory>()
        bindTypeLiteral<BrandExclusionFilterApplier.Factory>().to<RealBrandExclusionFilterApplier.Factory>()

        // Sample-related
        bind<RealRetailerBrandSampleEligibilityChecker.DataLoader>().to<LayoutRetailerBrandSampleEligibilityCheckerDataLoader>()
        bind<RetailerBrandSampleEligibilityChecker>().to<RealRetailerBrandSampleEligibilityChecker>()
        bind<RetailerSampleProgramEnrollmentChecker>().to<LayoutRetailerSampleProgramEnrollmentChecker>()
        bind<SampleBrandsRecommender>().to<RealSampleBrandsRecommender>()

        // Configs
        bind<Int>().annotatedWith(Names.named("maxNumberOfTokensInCarousel")).toInstance(30)
        bind<Int>().annotatedWith(Names.named("maxNumberOfTokensInSeeMorePage")).toInstance(100)
        bind<Int>().annotatedWith(Names.named("minNumberOfTokensInSeeMorePage")).toInstance(10)
        bind<Int>().annotatedWith(Names.named("more_from_brand_recommendations_to_cache")).toInstance(50)
    }
}

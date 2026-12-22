package com.faire.layout

import com.faire.brand.BrandMinimums
import com.faire.brand.cache.BrandsCache
import com.faire.brand.cache.LayoutBrandsCacheDataLoader
import com.faire.brand.cache.RealBrandsCache
import com.faire.brand.minimums.PreorderMinimumGroupingProvider
import com.faire.brand.promos.AbandonedCartExpiryProvider
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoCollectionFilteringService
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.LayoutAbandonedCartExpiryProvider
import com.faire.brand.promos.LayoutBrandPromoCollectionFetcherDataLoader
import com.faire.brand.promos.LayoutBrandPromoCollectionFilteringServiceDataLoader
import com.faire.brand.promos.LayoutBrandPromoDiscountMatcherRetailerLoader
import com.faire.brand.promos.LayoutFaireFundedPromoServiceDataLoader
import com.faire.brand.promos.LayoutProductBrandPromoCollectionLookupTableDataLoader
import com.faire.brand.promos.LayoutProductBrandPromoFetcherDataLoader
import com.faire.brand.promos.LayoutPromotionalDiscountMatchingCapsCacheDataLoader
import com.faire.brand.promos.LayoutPromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.ProductBrandPromoCollectionLookupTable
import com.faire.brand.promos.ProductBrandPromoFetcher
import com.faire.brand.promos.PromotionalEventFilterCriteriaProvider
import com.faire.brand.promos.RealProductBrandPromoCollectionLookupTable
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.brand.reviews.LayoutBrandReviewSummaryFetcher
import com.faire.brands.restrictions.LayoutBrandRestrictionRulesDataLoader
import com.faire.core.grow_with_faire.CoreGrowWithFaireChallengeService
import com.faire.core.misk.inject.KAbstractModule
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.direct.LayoutFaireDirectRelationshipFetcherDataLoader
import com.faire.homepage.LayoutGrowWithFaireChallengeDataLoader
import com.faire.layout.badges.LayoutCoreVolumeBasedDiscountServiceDataLoader
import com.faire.layout.brand_page.BrandPublishedCollectionsService
import com.faire.layout.brand_page.BuyItAgainRecommenderService
import com.faire.layout.brand_page.LayoutBrandPublishedCollectionsService
import com.faire.layout.brand_page.LayoutBrandSimilarityDataLoader
import com.faire.layout.brand_page.LayoutBuyItAgainRecommenderService
import com.faire.layout.brands.LayoutBrandMinimumsDataLoader
import com.faire.layout.brands.LayoutPreorderMinimumGroupingProvider
import com.faire.layout.orders.LayoutRetailerOrderedBrandsCacheDataLoader
import com.faire.layout.recommendations.LayoutRecommendableBrandsDataLoader
import com.faire.layout.retailers.CachedRetailerMilestoneDataLoader
import com.faire.layout.retailers.LayoutRetailerBoardDataLoader
import com.faire.layout.retailers.LayoutRetailerMarketListBrandFetcher
import com.faire.layout.retailers.LayoutRetailerMilestoneDataLoader
import com.faire.layout.retailers.LayoutRetailerStoreTypeFetcher
import com.faire.layout.retailers.RetailerBoardDataLoader
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.samples.LayoutBrandSampleProgramFetcher
import com.faire.layout.samples.LayoutSampleProductsToBuyRecommender
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.prepack.LayoutPrePackUtilsDataLoader
import com.faire.prepack.PrePackUtils
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.products.restrictions.LayoutProductGeoRestrictionRulesDataLoader
import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.recommendations.BrandSimilarity
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.recommendations.recommenders.product.fetcher.RealSuggestedProductWithSamplesFetcher
import com.faire.recommendations.recommenders.product.fetcher.SuggestedProductWithSamplesFetcher
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.retailers.LayoutAvailableMembershipDataLoader
import com.faire.retailers.LayoutRetailerGoogleStoreTypeDataLoader
import com.faire.retailers.RetailerGoogleStoreTypeFetcher
import com.faire.retailers.RetailerStoreTypeFetcher
import com.faire.retailers.StyleQuizStoreTypeFetcher
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insights.LayoutRetailerBrandInsightsFetcher
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.retailers.off_faire_match.LayoutRetailerOffFaireMatchManager
import com.faire.retailers.off_faire_match.RetailerOffFaireMatchManager
import com.faire.samples.BrandSampleProgramFetcher
import com.faire.samples.SampleProductsToBuyRecommender

internal object LayoutDataLoaderModule : KAbstractModule() {
    override fun configure() {
        // Data loaders for core-producer to fetch necessary data.
        bind<ProductBrandPromoCollectionLookupTable>().to<RealProductBrandPromoCollectionLookupTable>()
        bind<CoreInsiderEligibilityService.DataLoader>().to<LayoutAvailableMembershipDataLoader>()
        bind<ProductBrandPromoCollectionLookupTable.DataLoader>()
            .to<LayoutProductBrandPromoCollectionLookupTableDataLoader>()
        bind<BrandReviewSummaryFetcher>().to<LayoutBrandReviewSummaryFetcher>()
        bind<RetailerMilestoneDataLoader>().to<LayoutRetailerMilestoneDataLoader>()
        bind<CachedRetailerMilestoneDataLoader>().to<LayoutRetailerMilestoneDataLoader>()
        bind<RetailerBoardDataLoader>().to<LayoutRetailerBoardDataLoader>()
        bind<RetailerMarketListBrandFetcher>().to<LayoutRetailerMarketListBrandFetcher>()
        bind<BrandMinimums.DataLoader>().to<LayoutBrandMinimumsDataLoader>()
        bind<PreorderMinimumGroupingProvider>().to<LayoutPreorderMinimumGroupingProvider>()
        bind<RetailerOrderedBrandsCache.DataLoader>().to<LayoutRetailerOrderedBrandsCacheDataLoader>()
        bind<PromotionalEventFilterCriteriaProvider>().to<LayoutPromotionalEventFilterCriteriaProvider>()
        bind<PrePackUtils.DataLoader>().to<LayoutPrePackUtilsDataLoader>()
        bind<FaireDirectRelationshipFetcher.DataLoader>().to<LayoutFaireDirectRelationshipFetcherDataLoader>()
        bind<BrandRestrictionRules.DataLoader>().to<LayoutBrandRestrictionRulesDataLoader>()
        bind<ProductGeoRestrictionRules.DataLoader>().to<LayoutProductGeoRestrictionRulesDataLoader>()
        bind<FaireFundedPromoService.DataLoader>().to<LayoutFaireFundedPromoServiceDataLoader>()
        bind<ProductBrandPromoFetcher.DataLoader>().to<LayoutProductBrandPromoFetcherDataLoader>()
        bind<BrandPromoDiscountMatcher.RetailerLoader>().to<LayoutBrandPromoDiscountMatcherRetailerLoader>()
        bind<PromotionalDiscountMatchingCapsProvider.DataLoader>()
            .to<LayoutPromotionalDiscountMatchingCapsCacheDataLoader>()
        bind<BrandPromoCollectionFetcher.DataLoader>().to<LayoutBrandPromoCollectionFetcherDataLoader>()
        bind<BrandPromoCollectionFilteringService.DataLoader>().to<LayoutBrandPromoCollectionFilteringServiceDataLoader>()
        bind<AbandonedCartExpiryProvider>().to<LayoutAbandonedCartExpiryProvider>()
        bind<CoreVolumeBasedDiscountService.DataLoader>().to<LayoutCoreVolumeBasedDiscountServiceDataLoader>()
        bind<BrandSampleProgramFetcher>().to<LayoutBrandSampleProgramFetcher>()
        bind<SampleProductsToBuyRecommender>().to<LayoutSampleProductsToBuyRecommender>()
        bind<SuggestedProductWithSamplesFetcher.Factory>().to<RealSuggestedProductWithSamplesFetcher.Factory>()
        bind<BuyItAgainRecommenderService>().to<LayoutBuyItAgainRecommenderService>()
        bind<BrandPublishedCollectionsService>().to<LayoutBrandPublishedCollectionsService>()
        bind<RetailerBrandInsightsFetcher>().to<LayoutRetailerBrandInsightsFetcher>()
        bind<RetailerOffFaireMatchManager>().to<LayoutRetailerOffFaireMatchManager>()
        bind<RetailerStoreTypeFetcher>().to<LayoutRetailerStoreTypeFetcher>()
        bind<StyleQuizStoreTypeFetcher>().to<LayoutRetailerStoreTypeFetcher>()
        bind<RetailerGoogleStoreTypeFetcher.DataLoader>().to<LayoutRetailerGoogleStoreTypeDataLoader>()
        bind<BrandSimilarity.DataLoader>().to<LayoutBrandSimilarityDataLoader>()
        bind<RecommendableBrandsFilter.DataLoader>().to<LayoutRecommendableBrandsDataLoader>()
        bind<BrandsCache.DataLoader>().to<LayoutBrandsCacheDataLoader>()
        bind<BrandsCache>().to<RealBrandsCache>()
        bind<CoreGrowWithFaireChallengeService.DataLoader>().to<LayoutGrowWithFaireChallengeDataLoader>()
    }
}

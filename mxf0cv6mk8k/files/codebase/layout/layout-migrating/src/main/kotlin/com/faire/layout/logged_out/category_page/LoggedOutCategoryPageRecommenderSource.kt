package com.faire.layout.logged_out.category_page

import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender
import com.faire.layout.category_page.global_layout_recommenders.LoggedOutCategoryPageHeroBannerRecommender
import com.faire.layout.category_page.global_layout_recommenders.LoggedOutCategoryPageMoreInC3TilesRecommender
import com.faire.layout.category_page.global_layout_recommenders.LoggedOutCategoryPageSubcategoriesImageFanTileNavigationRecommender
import com.faire.layout.category_page.global_layout_recommenders.LoggedOutCategoryPageTopC3InC1GlobalRecommender
import com.faire.layout.category_page.global_layout_recommenders.SEOBlockGlobalRecommender
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryC2AndC3HeaderBannerRecommender
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryC4HeroBannerRecommender
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageBottomAvatarCarousel
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageBreadcrumb
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageFeaturedBrandsTitle
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageFilterPillBannerRecommender
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageHeaderBanner
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageProductTitle
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryPageShowroomEntryPointBannerRecommender
import com.faire.layout_compiler.page_template.RecommenderSource

object LoggedOutCategoryPageRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<LoggedOutCategoryPageHeroBannerRecommender>()
        recommender<LoggedOutCategoryC2AndC3HeaderBannerRecommender>()
        recommender<LoggedOutCategoryC4HeroBannerRecommender>()
        recommender<LoggedOutCategoryPageBreadcrumb>()
        recommender<LoggedOutCategoryPageHeaderBanner>()
        recommender<LoggedOutCategoryPageFilterPillBannerRecommender>()
        recommender<LoggedOutCategoryPageSubcategoriesImageFanTileNavigationRecommender>()
        recommender<CategoryPageCommunityCategoryBannerLayoutGlobalRecommender>()
        recommender<LoggedOutCategoryPageShowroomEntryPointBannerRecommender>()
        recommender<LoggedOutCategoryPageTopC3InC1GlobalRecommender>()
        recommender<LoggedOutCategoryPageMoreInC3TilesRecommender>()
        recommender<LoggedOutCategoryPageTopGmvBrandsGridRecommender>()
        recommender<LoggedOutCategoryPageBottomAvatarCarousel>()
        recommender<LoggedOutCategoryPageFeaturedBrandsTitle>()
        recommender<SEOBlockGlobalRecommender>()
        recommender<GlobalBrowseRecommendedBrandsRecommender>()
        recommender<LoggedOutCategoryPageProductTitle>()
    }
}

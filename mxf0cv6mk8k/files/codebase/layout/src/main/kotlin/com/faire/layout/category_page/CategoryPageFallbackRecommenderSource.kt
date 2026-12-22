package com.faire.layout.category_page

import com.faire.layout.browse.layout_recommenders.global_layout_recommenders.BrowseFullWidthTitleBannerImageRecommender
import com.faire.layout.browse.layout_recommenders.global_layout_recommenders.BrowseMobileSimpleTextBannerSduiProducerRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseFlashSalesRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecentlyViewedSduiRecommenderV2
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecommendedBrandsSduiProducerRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseWarehouseSaleRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageMarketAnnouncementBannerSduiProducerRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageNewApparelProductLayoutSduiRecommenderV2
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageShowroomMobileProductLayoutSduiRecommenderV2
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageVisualNavigationRecommender
import com.faire.layout.category_page.global_layout_recommenders.InsiderShoppingPageUpsellBannerRecommender
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesSduiRecommenderV2
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageFoodDrinkSampleBrandsRecommender
import com.faire.layout_compiler.page_template.RecommenderSource

/**
 * Every recommender class [CategoryPageLayoutCompiler]'s static fallback template
 * ([CategoryPageLayoutCompiler.FALLBACK_TEMPLATE]) can reference, each declared once.
 * [CategoryPageLayoutCompiler.FALLBACK_TEMPLATE] derives its name list from [allRecommenders], so
 * the two can't drift apart. A template slot that used to repeat a recommender (e.g. one per
 * platform) collapses to a single declaration here: [CategoryPageRecommenderSource] (the
 * per-request source consuming these names) already calls `.distinct()` on the resolved class list
 * before rendering, so a repeated name never rendered more than once — declaring the class twice
 * only affected the redundant, already-deduped Guice bind list, never the page output.
 *
 * This is also the class list [all recommenders bound][allRecommenders] for [CategoryPageLayoutCompiler]:
 * the dynamic ranking-key settings ([com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues],
 * which lives in the settings module and can't reference these classes directly) and algotorial overrides
 * ([com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier]) only ever reference names
 * already covered here, plus [CategoryPageTitleComponentProducerRecommender] (always prepended in
 * [CategoryPageLayoutCompiler.getPageTemplate]) — see the binding call site for that addition.
 *
 * [CategoryPageRecommenderSource] (the per-request source used for page-template ordering) can't be
 * used for this instead: its constructor resolves names against already-bound recommender instances,
 * which don't exist yet at Guice `configure()` time.
 */
internal object CategoryPageFallbackRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<CategoryPageVisualNavigationRecommender>()
        recommender<CategoryPageShowroomMobileProductLayoutSduiRecommenderV2>()
        recommender<InsiderShoppingPageUpsellBannerRecommender>()
        recommender<CategoryPageBuyFromSamplesSduiRecommenderV2>()
        recommender<CategoryPageFoodDrinkSampleBrandsRecommender>()
        recommender<BrowseRecommendedBrandsSduiProducerRecommender>()
        recommender<BrowseRecentlyViewedSduiRecommenderV2>()
        recommender<BrowseFlashSalesRecommender>()
        recommender<BrowseWarehouseSaleRecommender>()
        recommender<BrowseFullWidthTitleBannerImageRecommender>()
        recommender<BrowseMobileSimpleTextBannerSduiProducerRecommender>()
        recommender<CategoryPageCommunityCategoryBannerLayoutGlobalRecommender>()
        recommender<CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender>()
        recommender<CategoryPageNewApparelProductLayoutSduiRecommenderV2>()
        recommender<CategoryPageMarketAnnouncementBannerSduiProducerRecommender>()
    }
}

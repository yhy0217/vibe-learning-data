package com.faire.layout.discover_page

import com.faire.layout_compiler.page_template.RecommenderSource

internal object DiscoverPageRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<DiscoverPageFeaturedProductsLayoutRecommender>()
        recommender<DiscoverPageHeroBannerRecommender>()
        recommender<DiscoverPageHeroSduiRecommender>()
        recommender<DiscoverPageRelatedBrandSearchRecommender>()
        recommender<DiscoverPageTopReviewedBrandRecommender>()
    }
}

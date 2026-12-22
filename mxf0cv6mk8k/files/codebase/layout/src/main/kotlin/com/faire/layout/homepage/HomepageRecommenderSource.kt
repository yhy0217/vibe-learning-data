package com.faire.layout.homepage

import com.faire.layout.homepage.mobile_specific_recommenders.BrandReviewMobileHomepageBannerRecommender
import com.faire.layout.homepage.mobile_specific_recommenders.BrandReviewMobileHomepageBannerSduiRecommender
import com.faire.layout.homepage.mobile_specific_recommenders.HomepageCategoryPillsProducerRecommender
import com.faire.layout.homepage.relevance_recommenders.GrowWithFaireHomepageRecommender
import com.faire.layout.recommendations.sdui.ThematicIdeasSduiProducerRecommender
import com.faire.layout_compiler.page_template.RecommenderSource

object HomepageRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<HomepageCategoryPillsProducerRecommender>()
        recommender<GrowWithFaireHomepageRecommender>()
        recommender<HomepageShortcutsRecommender>()
        recommender<BrandReviewMobileHomepageBannerRecommender>()
        recommender<BrandReviewMobileHomepageBannerSduiRecommender>()
        recommender<RecentlyViewedProductsSduiRecommenderV2>()
        recommender<CriticalRestocksSduiRecommender>()
        recommender<ThematicIdeasSduiProducerRecommender>()
        recommender<HomepageBannerProducerRecommender>()
    }
}

package com.faire.layout.homepage

import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerHomepageRecommender
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerHomepageSduiProducerRecommender
import com.faire.layout.homepage.mobile_specific_recommenders.HomepageCategoryPillsProducerRecommender
import com.faire.layout.homepage.relevance_recommenders.jump_back_in_recommenders.FromYourMarketListSduiRecommenderV2
import com.faire.layout_compiler.page_template.RecommenderSource

object MarketsHomepageRecommenderSource : RecommenderSource() {
    val header = source {
        recommender<HomepageCategoryPillsProducerRecommender>()
        recommender<MarketHeroBannerHomepageRecommender>()
        recommender<MarketHeroBannerHomepageSduiProducerRecommender>()
    }
    val all = source {
        recommender<HomepageShortcutsRecommender>()
        recommender<RecentlyViewedProductsSduiRecommenderV2>()
        recommender<CriticalRestocksSduiRecommender>()
        recommender<HomepageBannerProducerRecommender>()
        recommender<FromYourMarketListSduiRecommenderV2>()
    }
}

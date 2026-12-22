package com.faire.layout.stores_like_yours

import com.faire.layout_compiler.page_template.RecommenderSource

internal object StoresLikeYoursPageRecommenderSource : RecommenderSource() {
    val modules = source {
        recommender<StoresLikeYoursHubTopStockedCategoriesProducerRecommender>()
        recommender<StoresLikeYoursHubTopReorderedProductsProducerRecommender>()
        recommender<StoresLikeYoursHubPopularNearYouProducerRecommender>()
        recommender<StoresLikeYoursHubMatchesYourStyleProducerRecommender>()
        recommender<StoresLikeYoursHubBrandsProducerRecommender>()
    }
}

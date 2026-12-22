package com.faire.layout.home_feed

import com.faire.layout_compiler.page_template.RecommenderSource

internal object HomeFeedRecommenderSource : RecommenderSource() {
    val title = source { recommender<HomeFeedTitleProducerRecommender>() }
    val grid = source { recommender<HomeFeedGridProducerRecommender>() }
    val storesLikeYours = source { recommender<HomeFeedStoresLikeYoursProducerRecommender>() }
}

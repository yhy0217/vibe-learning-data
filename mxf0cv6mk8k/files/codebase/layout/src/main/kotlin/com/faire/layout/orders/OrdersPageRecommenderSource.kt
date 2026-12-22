package com.faire.layout.orders

import com.faire.layout_compiler.page_template.RecommenderSource

object OrdersPageRecommenderSource : RecommenderSource() {
    val carousel = source {
        recommender<OrdersPageBannerCarouselProducerRecommender>()
    }
}

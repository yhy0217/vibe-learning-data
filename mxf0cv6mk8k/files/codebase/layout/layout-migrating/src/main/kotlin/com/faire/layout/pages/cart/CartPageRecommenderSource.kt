package com.faire.layout.pages.cart

import com.faire.layout_compiler.page_template.RecommenderSource

object CartPageRecommenderSource : RecommenderSource() {
    val recentlyViewed = source {
        recommender<CartPageRecentlyViewedSduiProducerRecommender>()
    }

    val productsYouMayLike = source {
        recommender<CartPageProductsYouMayLikeSduiProducerRecommender>()
    }
}

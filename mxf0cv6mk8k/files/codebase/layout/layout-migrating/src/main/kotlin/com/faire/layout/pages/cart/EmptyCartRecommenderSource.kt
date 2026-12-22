package com.faire.layout.pages.cart

import com.faire.layout_compiler.page_template.RecommenderSource

object EmptyCartRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<EmptyCartProductsYouMayLikeRecommender>()
        recommender<EmptyCartRecentlyViewedRecommender>()
    }
}

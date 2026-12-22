package com.faire.layout.product_page

import com.faire.layout_compiler.page_template.RecommenderSource

object LoggedOutProductPageRecommenderSource : RecommenderSource() {
    val legacyMiniShop = source {
        recommender<LoggedOutProductPageMoreFromBrandRecommender>()
    }

    val explore = source {
        recommender<LoggedOutProductPageRelatedProductsRecommender>()
        recommender<LoggedOutProductPageRelatedProductsSduiRecommender>()
    }
}

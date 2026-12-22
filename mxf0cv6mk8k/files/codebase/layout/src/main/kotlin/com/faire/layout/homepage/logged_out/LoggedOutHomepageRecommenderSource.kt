package com.faire.layout.homepage.logged_out

import com.faire.layout_compiler.page_template.RecommenderSource

object LoggedOutHomepageRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<LoggedOutHomepageGlobalProductsRecommender>()
        recommender<LoggedOutHomepageGeoProductsRecommender>()
    }
}

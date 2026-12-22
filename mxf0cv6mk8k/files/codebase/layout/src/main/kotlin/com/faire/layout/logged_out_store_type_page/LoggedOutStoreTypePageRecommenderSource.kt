package com.faire.layout.logged_out_store_type_page

import com.faire.layout_compiler.page_template.RecommenderSource

internal object LoggedOutStoreTypePageRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<LoggedOutStoreTypePageSubcategoryCarouselRecommender>()
        recommender<LoggedOutStoreTypePagePopularProductsLayoutElementRecommender>()
        recommender<LoggedOutStoreTypePageTopGmvBrandsGridRecommender>()
        recommender<LoggedOutStoreTypePageTopC3ImageFanCarouselRecommender>()
    }
}

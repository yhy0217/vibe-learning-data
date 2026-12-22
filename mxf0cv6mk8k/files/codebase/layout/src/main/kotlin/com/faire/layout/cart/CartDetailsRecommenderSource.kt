package com.faire.layout.cart

import com.faire.layout_compiler.page_template.RecommenderSource

object CartDetailsRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<CartDetailsPageReorderSduiProducerRecommender>()
        recommender<CartDetailsPageCompleteYourCartSduiProducerRecommender>()
    }
}

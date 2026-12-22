package com.faire.layout.post_atc_toast

import com.faire.layout_compiler.page_template.RecommenderSource

object PostAtcToastRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<PostAtcToastCompleteYourCartSduiProducerRecommender>()
    }
}

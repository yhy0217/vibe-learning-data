package com.faire.layout.faire_source_atc_mini_shop

import com.faire.layout_compiler.page_template.RecommenderSource

object FaireSourceAtcMiniShopRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<FaireSourceAtcMiniShopProductGridSduiProducerRecommender>()
    }
}

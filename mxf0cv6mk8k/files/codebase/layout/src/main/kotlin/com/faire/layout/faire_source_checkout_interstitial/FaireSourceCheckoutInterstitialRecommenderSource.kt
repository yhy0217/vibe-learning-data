package com.faire.layout.faire_source_checkout_interstitial

import com.faire.layout_compiler.page_template.RecommenderSource

object FaireSourceCheckoutInterstitialRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender>()
    }
}

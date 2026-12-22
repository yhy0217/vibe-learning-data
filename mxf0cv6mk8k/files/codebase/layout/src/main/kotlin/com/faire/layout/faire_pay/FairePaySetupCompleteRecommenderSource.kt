package com.faire.layout.faire_pay

import com.faire.layout_compiler.page_template.RecommenderSource

internal object FairePaySetupCompleteRecommenderSource : RecommenderSource() {
    val completeYourCart = source { recommender<FairePaySetupCompleteCompleteYourCartProducerRecommender>() }
    val ideasForYou = source { recommender<FairePaySetupCompleteIdeasForYouProducerRecommender>() }
}

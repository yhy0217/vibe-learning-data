package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.core.machine_learning.sagemaker.FakeSagemakerEndpoint
import com.faire.core.misk.inject.KAbstractModule

object TestDescriptionRecommendationModule : KAbstractModule() {
    override fun configure() {
        newMapBinder<String, FakeSagemakerEndpoint>().apply {
            addBinding(FakeSagemakerRecommendationFormatCheckEndpoint.NAME)
                .to<FakeSagemakerRecommendationFormatCheckEndpoint>()
            addBinding(FakeSageMakerHallucinationCheckerEndpoint.NAME)
                .to<FakeSageMakerHallucinationCheckerEndpoint>()
            addBinding(FakeSageMakerHallucinationValidationPromptGeneratorEndpoint.NAME)
                .to<FakeSageMakerHallucinationValidationPromptGeneratorEndpoint>()
            addBinding(FakeSageMakerReviseRecommendationPromptGeneratorEndpoint.NAME)
                .to<FakeSageMakerReviseRecommendationPromptGeneratorEndpoint>()
        }
    }
}

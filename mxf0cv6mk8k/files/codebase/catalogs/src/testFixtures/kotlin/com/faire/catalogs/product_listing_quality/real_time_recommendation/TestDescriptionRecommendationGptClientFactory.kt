package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGptClient
import com.faire.vendor.portkey.FakePortkeyClient

internal class TestDescriptionRecommendationGptClientFactory {
    val portkeyClient = FakePortkeyClient()
    val gptClient = DescriptionRecommendationGptClient(portkeyClient = portkeyClient)

    fun reset() {
        portkeyClient.reset()
    }
}

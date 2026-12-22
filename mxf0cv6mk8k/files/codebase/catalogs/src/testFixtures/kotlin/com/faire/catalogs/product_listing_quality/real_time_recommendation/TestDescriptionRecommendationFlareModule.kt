package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.core.misk.inject.KAbstractModule
import com.faire.flare.proto.client.FlareS2SServiceClient
import com.faire.flare.s2s.FakeFlareS2SServiceClient

object TestDescriptionRecommendationFlareModule : KAbstractModule() {
    override fun configure() {
        bind<FlareS2SServiceClient>().to<FakeFlareS2SServiceClient>()
    }
}

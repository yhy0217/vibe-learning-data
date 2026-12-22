package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.BrandPenaltyRPCServiceClient
import com.faire.core.misk.inject.KAbstractModule

object FakeBrandPenaltyRPCServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<BrandPenaltyRPCServiceClient>().to<FakeBrandPenaltyRPCServiceClient>()
    }
}

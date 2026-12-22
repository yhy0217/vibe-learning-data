package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.BrandPenaltyRPCServiceClient
import com.faire.brands.proto.GrpcBrandPenaltyRPCServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object BrandPenaltyRPCServiceClientModule : KAbstractModule() {
    @Singleton
    @Provides
    internal fun providesBrandPenaltyRPCServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): BrandPenaltyRPCServiceClient {
        val brandsBaseUrl = configVars.getString(BackendConfigKey.BRANDS_BASE_URL)
        return GrpcBrandPenaltyRPCServiceClient(s2sGrpcClientFactory.create(brandsBaseUrl))
    }
}

package com.faire.shipping.client

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.proto.GrpcShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.google.inject.Provides
import jakarta.inject.Singleton

object ShippingServiceApisClientModule : KAbstractModule() {
    @Singleton
    @Provides
    internal fun providesShippingApisServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): ShippingRPCServiceApisClient {
        val shippingBaseUrl = configVars.getString(BackendConfigKey.SHIPPING_BASE_URL)
        return GrpcShippingRPCServiceApisClient(s2sGrpcClientFactory.create(shippingBaseUrl))
    }
}

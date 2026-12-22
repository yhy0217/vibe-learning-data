package com.faire.shipping.client.fulfillment

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.proto.FulfillmentRPCServiceApisClient
import com.faire.shipping.proto.GrpcFulfillmentRPCServiceApisClient
import com.google.inject.Provides
import jakarta.inject.Singleton

object ShippingServiceFulfillmentClientModule : KAbstractModule() {
    override fun configure() {
        bind<ShippingServiceFulfillmentClient>().to<RPCShippingServiceFulfillmentClientAdapter>()
    }

    @Singleton
    @Provides
    internal fun providesFulfillmentRPCServiceApisClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): FulfillmentRPCServiceApisClient {
        val shippingBaseUrl = configVars.getString(BackendConfigKey.SHIPPING_BASE_URL)
        return GrpcFulfillmentRPCServiceApisClient(s2sGrpcClientFactory.create(shippingBaseUrl))
    }
}

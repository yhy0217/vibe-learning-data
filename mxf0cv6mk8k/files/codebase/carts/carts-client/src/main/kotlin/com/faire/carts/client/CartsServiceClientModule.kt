package com.faire.carts.client

import com.faire.carts.CartClient
import com.faire.carts.RealCartClient
import com.faire.carts.proto.CartsServiceClient
import com.faire.carts.proto.GrpcCartsServiceClient
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton

object CartsServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CartClient>().to<RealCartClient>()
    }

    @Singleton
    @Provides
    internal fun providesCartsServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CartsServiceClient {
        val cartsBaseUrl = configVars.getString(BackendConfigKey.CARTS_BASE_URL)
        val skipTransactionCheck = configVars.getBoolean(BackendConfigKey.CARTS_CLIENT_SKIP_TRANSACTION_CHECK)
        return GrpcCartsServiceClient(
            s2sGrpcClientFactory.create(
                serviceUrl = cartsBaseUrl,
                skipTransactionCheck = skipTransactionCheck,
            ),
        )
    }
}

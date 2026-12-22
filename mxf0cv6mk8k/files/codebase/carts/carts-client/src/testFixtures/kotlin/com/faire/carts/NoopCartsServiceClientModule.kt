package com.faire.carts

import com.faire.carts.client.CartsServiceClientModule
import com.faire.carts.proto.CartsServiceClient
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import com.google.inject.util.Modules

/**
 * This module is used to override the default [CartsServiceClient] binding with a noop implementation.
 */
object NoopCartsServiceClientModule : Module by Modules.override(CartsServiceClientModule).with(
    object : KAbstractModule() {
        override fun configure() {
            bind<CartsServiceClient>().to<NoopTestCartsServiceClient>()
        }
    },
)

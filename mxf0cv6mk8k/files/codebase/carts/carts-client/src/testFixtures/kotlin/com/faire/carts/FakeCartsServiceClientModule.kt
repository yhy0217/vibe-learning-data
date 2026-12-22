package com.faire.carts

import com.faire.carts.client.CartsServiceClientModule
import com.faire.carts.emulator.InMemoryBrandInvoiceDb
import com.faire.carts.emulator.InMemoryCartBrandDb
import com.faire.carts.emulator.InMemoryCartProductCollectionDb
import com.faire.carts.emulator.InMemoryCartProductDb
import com.faire.carts.emulator.InMemoryCartProductOptionDb
import com.faire.carts.emulator.InMemoryCartRetailerDb
import com.faire.carts.emulator.InMemoryCartUserDb
import com.faire.carts.proto.CartsServiceClient
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.stateful_fake.StatefulFakeModule
import com.google.inject.Module
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Named
import jakarta.inject.Singleton

object FakeCartsServiceClientModule : Module by Modules.override(CartsServiceClientModule).with(
    object : KAbstractModule() {
        override fun configure() {
            bind<CartsServiceClient>().to<FakeCartsServiceClient>()
            bindSet<ResettableFake> { to<FakeCartsServiceClient>() }

            install(SingleEventConsumerModule.create<InMemoryCartProductDb>())
            install(SingleEventConsumerModule.create<InMemoryCartProductOptionDb>())
            install(SingleEventConsumerModule.create<InMemoryCartProductCollectionDb>())
            install(SingleEventConsumerModule.create<InMemoryCartRetailerDb>())
            install(SingleEventConsumerModule.create<InMemoryCartUserDb>())
            install(SingleEventConsumerModule.create<InMemoryBrandInvoiceDb>())
            install(SingleEventConsumerModule.create<InMemoryCartBrandDb>())
        }

        @Provides
        @Singleton
        @Named("CartRpcRecorder")
        fun providesFakeRpcClientRequestRecorder(): FakeRpcClientRequestRecorder {
            return FakeRpcClientRequestRecorder()
        }
    },
    object : StatefulFakeModule() {
        override fun configure() {
            bindFake<FakeCartsServiceClient>()
        }
    },
)

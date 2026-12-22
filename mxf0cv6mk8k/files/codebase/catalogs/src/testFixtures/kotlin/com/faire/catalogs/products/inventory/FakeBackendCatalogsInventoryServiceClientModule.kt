package com.faire.catalogs.products.inventory

import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.core.misk.inject.KAbstractModule
import com.faire.stateful_fake.StatefulFakeModule

/**
 * Preferred test binding for [CatalogsInventoryRPCServiceClient].
 *
 * Consumer projects should install this module (or wrap it) instead of introducing another local
 * fake client implementation, so catalogs RPC behavior stays centralized.
 */
object FakeBackendCatalogsInventoryServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsInventoryRPCServiceClient>().to<FakeBackendCatalogsInventoryRPCServiceClient>()
        install(object : StatefulFakeModule() {
            override fun configure() {
                bindFake<FakeBackendCatalogsInventoryStore>()
            }
        })
    }
}

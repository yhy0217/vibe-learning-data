package com.faire.test.shop_integration

import com.faire.catalogs.products.inventory.FakeBackendCatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.test.shop_integration.clients.catalogs.TransactionGuardedCatalogsInventoryRPCServiceClient
import com.google.inject.Provides
import jakarta.inject.Singleton

/**
 * Provides shop-integration test binding for [CatalogsInventoryRPCServiceClient] with
 * transaction-boundary guardrails.
 *
 * This wraps the catalogs-owned fake (`FakeBackendCatalogsInventoryRPCServiceClient`) so tests
 * preserve the local "do not call inventory RPC inside a DB transaction" safety check without
 * re-implementing service semantics in shop-integration.
 */
internal object TestCatalogsInventoryServiceClientModule : KAbstractModule() {
    override fun configure() = Unit

    @Provides
    @Singleton
    fun provideCatalogsInventoryRpcServiceClient(
        fakeCatalogsInventoryRpcServiceClient: FakeBackendCatalogsInventoryRPCServiceClient,
        transactor: Transactor,
    ): CatalogsInventoryRPCServiceClient {
        return TransactionGuardedCatalogsInventoryRPCServiceClient(
            delegate = fakeCatalogsInventoryRpcServiceClient,
            transactor = transactor,
        )
    }
}

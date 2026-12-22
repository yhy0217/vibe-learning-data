package com.faire.catalogs.replication

import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Named
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class EnsureInventoryLocationReplicationFromCatalogsServiceTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(ReplicatedEntityWriteEnforcerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .withClassUnderTest(EnsureInventoryLocationReplicationFromCatalogsService::class)
        .build()

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var service: EnsureInventoryLocationReplicationFromCatalogsService

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var rpcClientRequestRecorder: FakeRpcClientRequestRecorder

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        rpcClientRequestRecorder.clear()
        brandToken = brandDbSeeder.seed(createInventoryLocation = false)
    }

    @Test
    fun `replicates a missing brand location from catalogs`() {
        val locationEvent = locationEvent(brandToken)
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addInventoryLocationEventPayload(locationEvent)

        service.checkAndAttemptInventoryLocationReplication(setOf(brandToken))

        assertThat(findBrandManagedLocationToken(brandToken)).isEqualTo(locationEvent.token)
    }

    @Test
    fun `does not call catalogs once the brand location is replicated`() {
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addInventoryLocationEventPayload(locationEvent(brandToken))
        service.checkAndAttemptInventoryLocationReplication(setOf(brandToken))
        rpcClientRequestRecorder.clear()

        service.checkAndAttemptInventoryLocationReplication(setOf(brandToken))

        assertThat(rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload))
            .isEmpty()
    }

    @Test
    fun `leaves the location missing when catalogs has none`() {
        service.checkAndAttemptInventoryLocationReplication(setOf(brandToken))

        assertThat(findBrandManagedLocationToken(brandToken)).isNull()
    }

    private fun findBrandManagedLocationToken(brandToken: Token<BRAND>) = transactor.callPrimaryReadOnly { session ->
        InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.BRAND,
        )?.token
    }

    private fun locationEvent(brandToken: Token<BRAND>) = InventoryLocationEvent(
        token = Token.generate(),
        version = 1L,
        brandToken = brandToken,
        brandShippingOriginToken = null,
        displayName = "Default",
        managedBy = InventoryLocationManagedBy.BRAND,
    )
}

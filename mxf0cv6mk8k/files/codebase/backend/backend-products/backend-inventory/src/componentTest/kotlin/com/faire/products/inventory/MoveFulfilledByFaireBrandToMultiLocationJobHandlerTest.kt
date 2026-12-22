package com.faire.products.inventory

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.brand.DbBrandFulfilledByFaireStatusChange
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.RPCCatalogsServiceClientAdapter
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryRPCServiceClient
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.test.ResettableFake
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.FakeJobLocker
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationBrandMetric
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationBrandMetric.BrandResult
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationFaireLocationCreatedMetric
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GetShipmentPreferencesResponse
import com.faire.proto.data.UpdateShipmentPreferencesResponse
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.SettingsBinderModule
import com.faire.settings.SettingsMutator
import com.faire.shipments.service.ShippingProfileService
import com.faire.shipping.client.fulfillment.FakeShippingServiceFulfillmentClient
import com.faire.shipping.client.fulfillment.ShippingServiceFulfillmentClient
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

@Singleton
private class FakeShippingProfileService @Inject constructor() : ShippingProfileService, ResettableFake {
    val faireWarehouseOriginBrandTokens = CopyOnWriteArrayList<Token<BRAND>>()

    override fun reset() {
        faireWarehouseOriginBrandTokens.clear()
    }

    override fun getShipmentPreferences(brandToken: Token<BRAND>): GetShipmentPreferencesResponse =
        throw UnsupportedOperationException()

    override fun createOrUpdateShipmentPreferences(
        brandToken: Token<BRAND>,
        canSetPackagingAndHandlingCosts: Boolean?,
        defaultPackagingAndHandlingFees: FaireMoney?,
    ): UpdateShipmentPreferencesResponse = throw UnsupportedOperationException()

    override fun createFaireWarehouseAddressIfMissing(brandToken: Token<BRAND>): Token<ADDRESS>? = null

    override fun ensureFaireWarehouseDefaultOrigin(brandToken: Token<BRAND>, warehouseAddressToken: Token<ADDRESS>?) {
        faireWarehouseOriginBrandTokens.add(brandToken)
    }

    override fun removeFaireManagedOrigins(brandToken: Token<BRAND>) = throw UnsupportedOperationException()
}

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class MoveFulfilledByFaireBrandToMultiLocationJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBrandFulfilledByFaireStatusChange::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(NoopEventPublisherModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting, FulfilledByFaireSetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<JobLocker>().to<FakeJobLocker>()
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    bind<ShippingProfileService>().to<FakeShippingProfileService>()
                    bind<CatalogsServiceClient>().to<RPCCatalogsServiceClientAdapter>()
                    bind<ShippingServiceFulfillmentClient>().to<FakeShippingServiceFulfillmentClient>()
                    install(
                        Modules.override(CatalogsServiceRPCInventoryClientModule)
                            .with(FakeCatalogsInventoryServiceClientModule),
                    )
                }
            },
        )
        .withClassUnderTest(MoveFulfilledByFaireBrandToMultiLocationJobHandler::class)
        .build()

    @Inject
    private lateinit var handler: MoveFulfilledByFaireBrandToMultiLocationJobHandler

    @Inject
    private lateinit var jobLocker: FakeJobLocker

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var catalogsInventoryRPCServiceClient: FakeCatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var shippingProfileService: FakeShippingProfileService

    @Inject
    private lateinit var shippingServiceFulfillmentClient: FakeShippingServiceFulfillmentClient

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed(createInventoryLocation = false)
        jobLocker.reasonForNotAcquiringLock = null
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026, true)
    }

    @Test
    fun `retries later without moving the brand when another run holds its lock`() {
        jobLocker.reasonForNotAcquiringLock = "held"

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertBrandMetric(BrandResult.LOCK_HELD)
    }

    @Test
    fun `skips a brand without multi-location inventory enabled`() {
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026, false)

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Multi-location inventory is not enabled for $brandToken")
        assertBrandMetric(BrandResult.SKIPPED_MULTI_LOCATION_DISABLED)
    }

    @Test
    fun `skips a brand without a BRAND inventory location`() {
        seedInventoryLocation(InventoryLocationManagedBy.FAIRE, brandShippingOriginToken = Token.generate())

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(
            catalogsRPCServiceClient.takeRequests(
                CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory,
            ),
        ).isEmpty()
    }

    @Test
    fun `moves the brand's options with its existing FAIRE inventory location`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedInventoryLocation(InventoryLocationManagedBy.FAIRE, brandShippingOriginToken = Token.generate())
        val productOptionToken = seedProductOption()

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(
            catalogsInventoryRPCServiceClient.takeRequests(
                CatalogsInventoryRPCServiceClient::InternalFindOrCreateFaireInventoryLocation,
            ),
        ).isEmpty()
        assertThat(
            catalogsRPCServiceClient
                .takeRequests(CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory)
                .flatMap { request -> request.optionMoves.map { it.productOptionToken } },
        ).containsExactly(productOptionToken.id)
        assertInventorySyncPausedAndResumed()
    }

    @Test
    fun `retries without moving anything when pausing the inventory sync fails`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedInventoryLocation(InventoryLocationManagedBy.FAIRE, brandShippingOriginToken = Token.generate())
        seedProductOption()
        shippingServiceFulfillmentClient.inventorySyncPauseFailure = IllegalStateException("shipping is unavailable")

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(TestErrorAppender.takeMessages()).containsExactly("Failed to move brand to multi-location inventory")
        assertThat(
            catalogsRPCServiceClient.takeRequests(
                CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory,
            ),
        ).isEmpty()
    }

    @Test
    fun `dry run without a FAIRE inventory location neither creates one nor moves options`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedProductOption()

        val jobRun = handler.handle(job(dryRun = true))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(
            catalogsInventoryRPCServiceClient.takeRequests(
                CatalogsInventoryRPCServiceClient::InternalFindOrCreateFaireInventoryLocation,
            ),
        ).isEmpty()
        assertThat(
            catalogsRPCServiceClient.takeRequests(
                CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory,
            ),
        ).isEmpty()
        assertBrandMetric(BrandResult.FINISHED, dryRun = true)
        assertThat(shippingServiceFulfillmentClient.getPauseInventorySyncRequests()).isEmpty()
    }

    @Test
    fun `creates the missing FAIRE inventory location and moves the brand's options`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val productOptionToken = seedProductOption()

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(
            catalogsInventoryRPCServiceClient.takeRequests(
                CatalogsInventoryRPCServiceClient::InternalFindOrCreateFaireInventoryLocation,
            ).map { it.brandToken },
        ).containsExactly(brandToken.id)
        assertThatMetric(FulfilledByFaireMultiLocationFaireLocationCreatedMetric).hasCountOf(1)
        assertBrandMetric(BrandResult.FINISHED)
        assertThat(
            catalogsRPCServiceClient
                .takeRequests(CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory)
                .flatMap { request -> request.optionMoves.map { it.productOptionToken } },
        ).containsExactly(productOptionToken.id)
    }

    @Test
    fun `creates the Faire warehouse origin for a pre-enrolled brand without a FAIRE inventory location`() {
        brandDbSeeder.setFulfilledByFaireStatus(brandToken, FulfilledByFaireStatusType.PRE_ENROLLED)
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(shippingProfileService.faireWarehouseOriginBrandTokens).containsExactly(brandToken)
    }

    @Test
    fun `does not create a Faire warehouse origin for a brand that is not in Fulfilled by Faire`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)

        handler.handle(job())

        assertThat(shippingProfileService.faireWarehouseOriginBrandTokens).isEmpty()
    }

    @Test
    fun `does not create a Faire warehouse origin when the FAIRE inventory location exists`() {
        brandDbSeeder.setFulfilledByFaireStatus(brandToken, FulfilledByFaireStatusType.PRE_ENROLLED)
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedInventoryLocation(InventoryLocationManagedBy.FAIRE, brandShippingOriginToken = Token.generate())

        handler.handle(job())

        assertThat(shippingProfileService.faireWarehouseOriginBrandTokens).isEmpty()
    }

    @Test
    fun `retries when creating the FAIRE inventory location fails`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        catalogsInventoryRPCServiceClient.throwException(
            CatalogsInventoryRPCServiceClient::InternalFindOrCreateFaireInventoryLocation,
        ) { IllegalStateException("catalogs is unavailable") }

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertBrandMetric(BrandResult.FAILED)
        assertThat(TestErrorAppender.takeMessages()).containsExactly("Failed to move brand to multi-location inventory")
    }

    @Test
    fun `retries later while catalogs has not created the FAIRE inventory location yet`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedProductOption()
        catalogsInventoryRPCServiceClient.setFaireShippingOriginMissing(true)

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertBrandMetric(BrandResult.WAITING_FOR_FAIRE_LOCATION)
        assertThat(
            catalogsRPCServiceClient.takeRequests(
                CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory,
            ),
        ).isEmpty()
    }

    @Test
    fun `retries when moving a product fails`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedInventoryLocation(InventoryLocationManagedBy.FAIRE, brandShippingOriginToken = Token.generate())
        seedProductOption()
        catalogsRPCServiceClient.throwException(
            CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory,
        ) { IllegalStateException("catalogs is unavailable") }

        val jobRun = handler.handle(job())

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertBrandMetric(BrandResult.FAILED)
        assertThat(TestErrorAppender.takeMessages()).containsExactly(
            "Failed to move product to multi-location inventory",
            "Failed to move brand to multi-location inventory",
        )
        assertThat(shippingServiceFulfillmentClient.getPauseInventorySyncRequests().map { it.brandToken })
            .containsExactly(brandToken.id)
        assertThat(shippingServiceFulfillmentClient.getResumeInventorySyncRequests()).isEmpty()
    }

    private fun job(dryRun: Boolean = false): MoveFulfilledByFaireBrandToMultiLocationJob {
        return MoveFulfilledByFaireBrandToMultiLocationJob(brandToken = brandToken, dryRun = dryRun)
    }

    private fun seedProductOption(): Token<PRODUCT_OPTION> {
        val productToken = serviceEventFixture.createProduct(brandToken = brandToken).token
        val productOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            name = "Default Option",
        ).token
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
        return productOptionToken
    }

    private fun seedInventoryLocation(
        managedBy: InventoryLocationManagedBy,
        brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null,
    ) {
        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = Token.generate(),
                version = 0,
                brandToken = brandToken,
                brandShippingOriginToken = brandShippingOriginToken,
                displayName = "Warehouse",
                managedBy = managedBy,
            ),
        )
    }

    private fun assertInventorySyncPausedAndResumed() {
        assertThat(shippingServiceFulfillmentClient.getPauseInventorySyncRequests().map { it.brandToken })
            .containsExactly(brandToken.id)
        assertThat(shippingServiceFulfillmentClient.getResumeInventorySyncRequests().map { it.brandToken })
            .containsExactly(brandToken.id)
    }

    private fun assertBrandMetric(result: BrandResult, dryRun: Boolean = false) {
        assertThatMetric(FulfilledByFaireMultiLocationBrandMetric)
            .withLabels(
                FulfilledByFaireMultiLocationBrandMetric.Labels.RESULT withValue result,
                FulfilledByFaireMultiLocationBrandMetric.Labels.DRY_RUN withValue dryRun,
            )
            .hasCountOf(1)
    }
}

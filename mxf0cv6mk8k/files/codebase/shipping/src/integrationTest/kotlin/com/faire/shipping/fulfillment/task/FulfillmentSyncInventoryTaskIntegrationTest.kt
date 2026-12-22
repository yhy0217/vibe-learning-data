package com.faire.shipping.fulfillment.task

import com.faire.catalogs.products.inventory.FakeCatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariation
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobInventoryLevelItem
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryTaskIntegrationTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var catalogsInventoryRPCServiceClient: FakeCatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setup() {
        jobPublisher.clearAllJobs()
        shipbobServiceApi.clearInventoryLevels()
        shipbobServiceApi.clearBundleProducts()
        catalogsInventoryRPCServiceClient.clearRequests()
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026, false)
    }

    @Test
    fun `task publishes FulfillmentSyncInventoryJob for brands with valid credentials`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        createCredentialsForBrand(brandToken1)
        createCredentialsForBrand(brandToken2)

        taskRunner.runTask<FulfillmentSyncInventoryTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<FulfillmentSyncInventoryJob>()
        assertThat(publishedJobs.map { it.brandToken }).contains(brandToken1, brandToken2)
    }

    @Test
    fun `task does not publish jobs when no brands have valid credentials`() {
        taskRunner.runTask<FulfillmentSyncInventoryTask>()
        assertThat(jobPublisher.takePublishedJobs<FulfillmentSyncInventoryJob>()).isEmpty()
    }

    @Test
    fun `task does not publish jobs for brands with expired credentials`() {
        val brandToken = Token.generate<BRAND>()
        createCredentialsForBrand(brandToken, refreshTokenExpiresInDays = -1)
        taskRunner.runTask<FulfillmentSyncInventoryTask>()
        assertThat(jobPublisher.takePublishedJobs<FulfillmentSyncInventoryJob>()).isEmpty()
    }

    @Test
    fun `task does not publish jobs for brands with INVENTORY_SYNC config disabled`() {
        val enabledBrand = Token.generate<BRAND>()
        val disabledBrand = Token.generate<BRAND>()
        createCredentialsForBrand(enabledBrand)
        createCredentialsForBrand(disabledBrand)

        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = disabledBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.INVENTORY_SYNC,
                enabled = false,
            )
        }

        taskRunner.runTask<FulfillmentSyncInventoryTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<FulfillmentSyncInventoryJob>()
        assertThat(publishedJobs.map { it.brandToken }).contains(enabledBrand)
        assertThat(publishedJobs.map { it.brandToken }).doesNotContain(disabledBrand)
    }

    @Test
    fun `Inventory sync page job re-fetches inventory at processing time`() {
        val brandToken = Token.generate<BRAND>()
        val vendorInventoryId = 12345

        val product = inActionScope {
            productBuilderProvider.get()
                .setUnitMultiplier(1)
                .build(brandToken = brandToken)
        }
        val productOptionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        createProductVendorMatch(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
            vendorInventoryId = vendorInventoryId.toString(),
        )

        // Set up initial inventory: item X = 50
        addInventoryLevel(
            inventoryId = vendorInventoryId,
            name = "Test Product Option",
            sku = productOptionToken.id,
            onHand = 50,
        )

        // Run task and process FulfillmentSyncInventoryJob
        // This fetches inventory (50) and publishes page job with vendorInventoryIds
        taskRunner.runTask<FulfillmentSyncInventoryTask>()
        jobPublisher.processJobsOfType<FulfillmentSyncInventoryJob>()

        // Verify the page job was published with the vendorInventoryIds
        val pageJobs = jobPublisher.publishedJobs<FulfillmentSyncInventoryPageJob>()
        assertThat(pageJobs).hasSize(1)
        assertThat(pageJobs.single().vendorInventoryIds).containsExactly(vendorInventoryId.toString())

        // Change fake inventory: item X = 100 (simulating inventory change between job publish and processing)
        shipbobServiceApi.clearInventoryLevels()
        addInventoryLevel(
            inventoryId = vendorInventoryId,
            name = "Test Product Option",
            sku = productOptionToken.id,
            onHand = 100,
        )

        // Process FulfillmentSyncInventoryPageJob
        // This should re-fetch inventory (100) and write to Faire
        jobPublisher.processJobsOfType<FulfillmentSyncInventoryPageJob>()

        // Assert inventory was set to 100, not 50
        val resetInventoryRequests =
            catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits)
        assertThat(resetInventoryRequests).hasSize(1)
        with(resetInventoryRequests.single()) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(quantities).hasSize(1)
            assertThat(quantities[productOptionToken.id]?.onHand).isEqualTo(InventoryQuantity.Quantity.get(100).toProto())
        }
    }

    @Test
    fun `Inventory sync skips soft-deleted products`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)

        val deletedProduct = inActionScope {
            productBuilderProvider.get()
                .setUnitMultiplier(1)
                .addProductOption(listOf(ProductVariation(name = "Color", value_ = "Blue")))
                .setLifecycleState(LifecycleState.SOFT_DELETED)
                .build(brandToken = brandToken)
        }

        val deletedProductToken = deletedProduct.token!!.toToken<PRODUCT>()
        val deletedOptionToken = deletedProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val vendorInventoryId = 11111

        createProductVendorMatch(deletedProductToken, deletedOptionToken, vendorInventoryId.toString())
        addInventoryLevel(inventoryId = vendorInventoryId, name = deletedOptionToken.id, sku = deletedOptionToken.id, onHand = 10)

        taskRunner.runTask<FulfillmentSyncInventoryTask>()
        jobPublisher.processJobsOfType<FulfillmentSyncInventoryJob>()
        jobPublisher.processJobsOfType<FulfillmentSyncInventoryPageJob>()

        val resetRequests =
            catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits)
        assertThat(resetRequests).isEmpty()
    }

    @Test
    fun `Inventory sync skips soft-deleted product options`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)

        val product = inActionScope {
            productBuilderProvider.get()
                .setUnitMultiplier(1)
                .addProductOption(listOf(ProductVariation(name = "Color", value_ = "Blue")))
                .addProductOption(listOf(ProductVariation(name = "Color", value_ = "Red"))) {
                    lifecycleState(LifecycleState.SOFT_DELETED)
                }
                .build(brandToken = brandToken)
        }

        val productToken = product.token!!.toToken<PRODUCT>()
        val activeVendorInventoryId = 11111
        val deletedVendorInventoryId = 22222
        val activeOptionToken = product.options.first { it.lifecycleState != LifecycleState.SOFT_DELETED }.token!!.toToken<PRODUCT_OPTION>()
        val deletedOptionToken = product.options.first { it.lifecycleState == LifecycleState.SOFT_DELETED }.token!!.toToken<PRODUCT_OPTION>()

        createProductVendorMatch(productToken, activeOptionToken, activeVendorInventoryId.toString())
        createProductVendorMatch(productToken, deletedOptionToken, deletedVendorInventoryId.toString())

        addInventoryLevel(inventoryId = activeVendorInventoryId, name = activeOptionToken.id, sku = activeOptionToken.id, onHand = 10)
        addInventoryLevel(inventoryId = deletedVendorInventoryId, name = deletedOptionToken.id, sku = deletedOptionToken.id, onHand = 10)

        taskRunner.runTask<FulfillmentSyncInventoryTask>()
        jobPublisher.processJobsOfType<FulfillmentSyncInventoryJob>()
        jobPublisher.processJobsOfType<FulfillmentSyncInventoryPageJob>()

        val resetRequests =
            catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits)
        assertThat(resetRequests).hasSize(1)
        with(resetRequests.single()) {
            assertThat(quantities.keys).containsExactly(activeOptionToken.id)
            assertThat(quantities.keys).doesNotContain(deletedOptionToken.id)
        }
    }

    private fun createCredentialsForBrand(
        brandToken: Token<BRAND>,
        accessTokenExpiresInSeconds: Int = 3600,
        refreshTokenExpiresInDays: Int = 30,
    ) {
        // Pure test-state seeding via the session-based createOrUpdate overload. The task under test
        // drives the read path.
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("valid_access_token"),
                refreshToken = SecretString("valid_refresh_token"),
                accessTokenExpiresAt = clock.currentDateTime().plusSeconds(accessTokenExpiresInSeconds),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(refreshTokenExpiresInDays),
            )
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.INVENTORY_SYNC,
                enabled = true,
            )
        }
    }

    private fun <T> inActionScope(block: () -> T): T {
        return actionScopedRequestInformationProvider.enteringActionScope(block)
    }

    private fun addInventoryLevel(
        inventoryId: Int,
        name: String,
        sku: String,
        onHand: Int,
        committed: Int = 0,
    ) {
        shipbobServiceApi.addInventoryLevel(
            ShipbobInventoryLevelItem(
                inventoryId = inventoryId,
                name = name,
                sku = sku,
                totalOnHandQuantity = onHand,
                totalCommittedQuantity = committed,
                totalFulfillableQuantity = onHand,
                totalSellableQuantity = 0,
                totalBackorderedQuantity = 0,
                totalAwaitingQuantity = 0,
                totalExceptionQuantity = 0,
                totalInternalTransferQuantity = 0,
            ),
        )
    }

    private fun createProductVendorMatch(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        vendorInventoryId: String,
    ) {
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = productOptionToken,
                vendorProductId = vendorInventoryId,
                vendorInventoryId = vendorInventoryId,
                syncedAt = clock.currentDateTime(),
            )
        }
    }
}

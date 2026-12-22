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
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.FulfillmentSetting
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBundleInventoryJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobBundleDefinition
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
internal class FulfillmentSyncBundleInventoryTaskIntegrationTest {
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
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var catalogsInventoryRPCServiceClient: FakeCatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setup() {
        jobPublisher.clearAllJobs()
        shipbobServiceApi.clearInventoryLevels()
        shipbobServiceApi.clearBundleProducts()
        catalogsInventoryRPCServiceClient.clearRequests()
        settingsMutator.writeSingleValue(FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026, false)
    }

    @Test
    fun `task computes and writes bundle inventory from components`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622, true)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620, true)

        val bundleVendorInventoryId = 999
        val componentVendorInventoryId = 111

        // The bundle is a regular Faire product/option; its availability is computed from its component.
        val bundleProduct = inActionScope {
            productBuilderProvider.get().setUnitMultiplier(1).build(brandToken = brandToken)
        }
        val bundleOptionToken = bundleProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        createProductVendorMatch(
            productToken = bundleProduct.token!!.toToken(),
            productOptionToken = bundleOptionToken,
            vendorInventoryId = bundleVendorInventoryId.toString(),
        )

        // A Faire-product component, resolved via its vendor match. 10 on-hand, 2 per bundle => 5 bundles.
        val componentOptionToken = Token.generate<PRODUCT_OPTION>()
        createProductVendorMatch(
            productToken = Token.generate(),
            productOptionToken = componentOptionToken,
            vendorInventoryId = componentVendorInventoryId.toString(),
        )
        addInventoryLevel(inventoryId = componentVendorInventoryId, sku = componentOptionToken.id, onHand = 10)

        shipbobServiceApi.addBundleProduct(
            inventoryId = bundleVendorInventoryId.toLong(),
            bundleDefinition = listOf(
                ShipbobBundleDefinition(
                    productId = 1,
                    variantId = 2,
                    variantSku = componentOptionToken.id,
                    quantity = 2,
                ),
            ),
        )

        taskRunner.runTask<FulfillmentSyncBundleInventoryTask>()
        jobPublisher.processJobsOfType<FulfillmentSyncBundleInventoryJob>()

        val resetRequests =
            catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits)
        assertThat(resetRequests).hasSize(1)
        with(resetRequests.single()) {
            assertThat(productToken).isEqualTo(bundleProduct.token)
            assertThat(quantities.keys).containsExactly(bundleOptionToken.id)
            // floor(10 / 2) = 5 bundles * unitMultiplier 1 = 5
            assertThat(quantities.getValue(bundleOptionToken.id).onHand?.quantity).isEqualTo(5L)
        }
    }

    @Test
    fun `task does not publish jobs when bundle inventory toggle is disabled`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622, false)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620, true)

        taskRunner.runTask<FulfillmentSyncBundleInventoryTask>()

        assertThat(jobPublisher.takePublishedJobs<FulfillmentSyncBundleInventoryJob>()).isEmpty()
    }

    @Test
    fun `task does not publish jobs when skip bundle inventory sync toggle is disabled`() {
        // The compute job must not run unless the main sync is also skipping bundles, otherwise the 30-min sync would
        // zero out the value we compute here.
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622, true)
        settingsMutator.writeSingleValue(FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620, false)

        taskRunner.runTask<FulfillmentSyncBundleInventoryTask>()

        assertThat(jobPublisher.takePublishedJobs<FulfillmentSyncBundleInventoryJob>()).isEmpty()
    }

    private fun <T> inActionScope(block: () -> T): T {
        return actionScopedRequestInformationProvider.enteringActionScope(block)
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

    private fun addInventoryLevel(inventoryId: Int, sku: String, onHand: Int) {
        shipbobServiceApi.addInventoryLevel(
            ShipbobInventoryLevelItem(
                inventoryId = inventoryId,
                name = sku,
                sku = sku,
                totalOnHandQuantity = onHand,
                totalCommittedQuantity = 0,
                totalFulfillableQuantity = 0,
                totalSellableQuantity = 0,
                totalBackorderedQuantity = 0,
                totalAwaitingQuantity = 0,
                totalExceptionQuantity = 0,
                totalInternalTransferQuantity = 0,
            ),
        )
    }
}

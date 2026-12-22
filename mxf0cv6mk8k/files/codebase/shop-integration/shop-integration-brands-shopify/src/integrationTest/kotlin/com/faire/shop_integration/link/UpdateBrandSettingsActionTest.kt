package com.faire.shop_integration.link

import com.faire.api.isUnwrappedTypedServiceException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.PosLocation
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PosLocationStatus
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_DEFAULT_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.exception.FulfillmentSyncException
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushAllContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushScopedContentJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPushAllPricesJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.sync.shopify.CreateOrDeleteShopifyCollectionForPerformanceTrackingJob
import com.faire.shop_integration.match.RunAutomaticSkuMatcherJob
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJobHandler
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.Requirement
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit
import java.util.stream.Stream

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class UpdateBrandSettingsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var shopifyLocationPullerJobHandler: ShopifyLocationPullerJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        shopifyMerchantDataStores.createDefaultLocationOnInit = false
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder
            .get()
            .buildBrandTester()
    }

    @Test
    fun `update brand settings`() {
        val settings = brandsPosTester.getBrandSettings()

        val newSettings = settings.copy(
            push_orders = false,
            automatic_sku_matching = false,
            inventory_sync = true,
            order_tags = listOf("haha", "hi hi"),
            deduct_tester_inventory = true,
            defaultCaseSize = 2,
            defaultMinOrderQuantity = 2,
            shopify_settings = BrandShopifySettings(
                order_payment = BrandShopifySettings.OrderPaymentType.AUTHORIZED,
                order_commission = BrandShopifySettings.OrderCommissionType.AS_LINE_ITEM,
                order_name = BrandShopifySettings.OrderNameType.SHOPIFY_ORDER_NUMBER,
                shareShopifyPerformanceDataWithFaire = false,
            ),
            retail_price_conversion_setting = PriceConversionSetting(percentage = 200),
            wholesale_price_conversion_setting = PriceConversionSetting(percentage = 100),
            importProductsToFaireAs = BrandCatalogImport.ProductCreationLifecycleState.DRAFT,
        )

        val updatedSettings = brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = newSettings,
            ),
        )
        assertThat(updatedSettings).isEqualTo(newSettings)

        val flippedSettings = newSettings.copy(
            push_orders = true,
            automatic_sku_matching = true,
            inventory_sync = false,
            order_tags = listOf("Faire"),
            deduct_tester_inventory = false,
            defaultCaseSize = 3,
            defaultMinOrderQuantity = 3,
            shopify_settings = BrandShopifySettings(
                order_payment = BrandShopifySettings.OrderPaymentType.PAID,
                order_commission = BrandShopifySettings.OrderCommissionType.DO_NOT_SHOW,
                order_name = BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN,
                shareShopifyPerformanceDataWithFaire = true,
            ),
            retail_price_conversion_setting = PriceConversionSetting(percentage = 100),
            wholesale_price_conversion_setting = PriceConversionSetting(percentage = 80),
            importProductsToFaireAs = BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = flippedSettings),
        )
        assertThat(brandsPosTester.getBrandSettings()).isEqualTo(flippedSettings)
    }

    @Test
    fun `saves the default minimum order quantity`() {
        updateDefaultQuantities(defaultCaseSize = 1, defaultMinOrderQuantity = 12)

        assertThat(brandsPosTester.getBrandSettings().defaultMinOrderQuantity).isEqualTo(12)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1_000_001])
    fun `rejects a default minimum order quantity of 0 or above the cap`(defaultMinOrderQuantity: Int) {
        assertThatThrownBy {
            updateDefaultQuantities(defaultCaseSize = 1, defaultMinOrderQuantity = defaultMinOrderQuantity)
        }.isBadRequestContaining("Minimum order quantity must be between 1 and 1000000.")
    }

    @Test
    fun `caps the default minimum order quantity at the limit when the case size is above it and the toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116, false)

        updateDefaultQuantities(defaultCaseSize = 2_000_000, defaultMinOrderQuantity = null)

        assertThat(brandsPosTester.getBrandSettings().defaultMinOrderQuantity).isEqualTo(1_000_000)
    }

    @Test
    fun `writes the case size as the default minimum order quantity when the default MOQ toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116, false)

        updateDefaultQuantities(defaultCaseSize = 6, defaultMinOrderQuantity = null)
        assertThat(brandsPosTester.getBrandSettings().defaultMinOrderQuantity).isEqualTo(6)

        updateDefaultQuantities(defaultCaseSize = 4, defaultMinOrderQuantity = 10)
        assertThat(brandsPosTester.getBrandSettings().defaultMinOrderQuantity).isEqualTo(4)
    }

    @Test
    fun `leaves the default minimum order quantity alone on a case size change when the default MOQ toggle is on`() {
        updateDefaultQuantities(defaultCaseSize = 6, defaultMinOrderQuantity = null)

        with(brandsPosTester.getBrandSettings()) {
            assertThat(defaultCaseSize).isEqualTo(6)
            assertThat(defaultMinOrderQuantity).isEqualTo(1)
        }
    }

    @Test
    fun `saves a default minimum order quantity that is a multiple of the new case size`() {
        updateDefaultQuantities(defaultCaseSize = 6, defaultMinOrderQuantity = 18)

        with(brandsPosTester.getBrandSettings()) {
            assertThat(defaultCaseSize).isEqualTo(6)
            assertThat(defaultMinOrderQuantity).isEqualTo(18)
        }
    }

    @Test
    fun `accepts a save that resends a stored default minimum order quantity that is not a whole case`() {
        updateDefaultQuantities(defaultCaseSize = 6, defaultMinOrderQuantity = null)

        brandsPosTester.updateBrandSettings { settings -> settings.copy(order_tags = listOf("Faire")) }

        with(brandsPosTester.getBrandSettings()) {
            assertThat(order_tags).containsExactly("Faire")
            assertThat(defaultMinOrderQuantity).isEqualTo(1)
        }
    }

    @Test
    fun `saves a default minimum order quantity equal to the case size`() {
        updateDefaultQuantities(defaultCaseSize = 6, defaultMinOrderQuantity = 6)

        assertThat(brandsPosTester.getBrandSettings().defaultMinOrderQuantity).isEqualTo(6)
    }

    @Test
    fun `rejects a default minimum order quantity that is not a multiple of the case size when the toggle is on`() {
        assertThatThrownBy {
            updateDefaultQuantities(defaultCaseSize = 6, defaultMinOrderQuantity = 10)
        }.isBadRequestContaining("Minimum order quantity must be a multiple of the case size (6).")

        with(brandsPosTester.getBrandSettings()) {
            assertThat(defaultCaseSize).isEqualTo(1)
            assertThat(defaultMinOrderQuantity).isEqualTo(1)
        }
    }

    @Test
    fun `update brand settings throws error on invalid tags`() {
        val newTags = listOf("ha,ha", "hi hi", "valid")
        val newSettings = brandsPosTester.getBrandSettings().copy(order_tags = newTags)
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
            )
        }.isBadRequestContaining("Invalid order_tags: [\"ha,ha\"]. Must not contain comma")
    }

    @Test
    fun `clear order tags for brand and leave price settings unchanged`() {
        with(brandsPosTester.getBrandSettings()) {
            assertThat(order_tags).containsExactly("Faire", "Wholesale")
            assertDefaultPriceConversionSettings(this)
        }

        val newSettings = brandsPosTester.getBrandSettings().copy(order_tags = listOf())
        brandsPosTester.updateBrandSettings(RetailerPosUpdateBrandSettingsRequest(settings = newSettings))

        val updatedSettings = brandsPosTester.getBrandSettings()
        assertThat(updatedSettings.order_tags).isEmpty()
        assertDefaultPriceConversionSettings(updatedSettings)
    }

    @Test
    fun `toggle on and off automatic product matching setting`() {
        brandsPosTester.toggleAutomaticProductMatching(false)

        clock.advance(1, TimeUnit.DAYS)
        val automaticProductMatchingToggledOnAt = clock.currentTimeMillis()
        brandsPosTester.toggleAutomaticProductMatching(true)

        assertThat(jobPublisher.publishedJobsCount<RunAutomaticSkuMatcherJob>()).isEqualTo(1)

        with(brandsPosTester.getSummary()) {
            assertThat(lastSkuMatchingJobStartedAt).isEqualTo(automaticProductMatchingToggledOnAt)
            assertThat(lastSkuMatchingJobCompletedAt).isEqualTo(automaticProductMatchingToggledOnAt)
        }

        brandsPosTester.toggleAutomaticProductMatching(false)
        with(brandsPosTester.getSummary()) {
            assertThat(lastSkuMatchingJobStartedAt).isNull()
            assertThat(lastSkuMatchingJobCompletedAt).isNull()
        }
    }

    @Test
    fun `toggle pushPrices setting`() {
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.pushPrices).isTrue()

        brandsPosTester.togglePushPrices(pushPrices = false)
        assertThat(brandsPosTester.getBrandSettings().pushPrices).isFalse()

        brandsPosTester.togglePushPrices(pushPrices = true)
        assertThat(brandsPosTester.getBrandSettings().pushPrices).isTrue()
    }

    @Test
    fun `toggle content sync setting`() {
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.contentSync).isFalse()

        brandsPosTester.enableAllContentSyncFields()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()

        brandsPosTester.disableContentSync()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isFalse()
    }

    @Test
    fun `toggle content sync setting to on publishes scoped content job when only partial fields are enabled`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.disableContentSync()
            val now = clock.currentInstant()
            dbBrandLink.enablePushSku(now)
            // contentSync now reads off the master bit, so it must be set explicitly here too.
            dbBrandLink.enableContentSyncMaster(now)
            session.update(dbBrandLink)
        }

        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()

        brandsPosTester.enableAllContentSyncFields()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()
        // SKU was already enabled, so only the remaining fields are newly-enabled and scoped.
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>().single().fields)
            .isEqualTo(ContentSyncField.entries.toSet() - ContentSyncField.SKU)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            assertThat(dbBrandLink.fullContentSyncEnabled).isTrue()
        }
    }

    @Test
    fun `re-toggling content sync to on when already on preserves partial field selection and publishes no job`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.disableContentSync()
            val now = clock.currentInstant()
            dbBrandLink.enablePushSku(now)
            dbBrandLink.enableContentSyncMaster(now)
            session.update(dbBrandLink)
        }

        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()

        brandsPosTester.updateBrandSettings { settings -> settings.copy(contentSync = true) }
        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            assertThat(dbBrandLink.fullContentSyncEnabled).isFalse()
            assertThat(dbBrandLink.pushSku).isTrue()
        }
    }

    @Test
    fun `toggle content sync setting to on with no prior fields set publishes all-content job`() {
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.contentSync).isFalse()

        // false -> true with no prior fields set: this is the all-fields backfill, not a scoped one.
        brandsPosTester.enableAllContentSyncFields()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>()).isNotEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()

        // Set content sync from true -> true
        brandsPosTester.enableAllContentSyncFields()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isTrue()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()

        // Set content sync from true -> false
        brandsPosTester.disableContentSync()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isFalse()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()

        // Set content sync from false -> false
        brandsPosTester.disableContentSync()
        assertThat(brandsPosTester.getBrandSettings().contentSync).isFalse()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()
    }

    @Test
    fun `cannot toggle content sync setting for brand on V1 Sales Channel`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)
            session.delete(dbBrandLink!!.releaseStatuses!!)
        }

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.contentSync).isFalse()

        brandsPosTester.toggleContentSync(contentSync = true)
        assertThat(brandsPosTester.getBrandSettings().contentSync).isFalse()

        brandsPosTester.toggleContentSync(contentSync = false)
        assertThat(brandsPosTester.getBrandSettings().contentSync).isFalse()
    }

    @Test
    fun `update importProductsToFaireAs setting`() {
        assertThat(brandsPosTester.getBrandSettings().importProductsToFaireAs).isEqualTo(
            BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED,
        )

        brandsPosTester.setImportProductsToFaireAs(BrandCatalogImport.ProductCreationLifecycleState.DRAFT)
        assertThat(brandsPosTester.getBrandSettings().importProductsToFaireAs).isEqualTo(
            BrandCatalogImport.ProductCreationLifecycleState.DRAFT,
        )
    }

    @Test
    fun `update brand inventory sync locations`() {
        val location1 = shopifyClient.addLocation("1")
        val location2 = shopifyClient.addLocation("2")
        val location3 = shopifyClient.addLocation("3")
        brandsPosTester.toggleInventorySyncSetting(true)
        shopifyLocationPullerJobHandler.handle(
            ShopifyLocationPullerJob(
                brandsPosTester.posLinkToken!!,
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(PosLocationInventorySyncMode.ALL_LOCATIONS)
            assertThat(inventorySyncLocations).containsExactlyInAnyOrder(
                PosLocation(
                    id = location1.id.toString(),
                    name = "1",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
                PosLocation(
                    id = location2.id.toString(),
                    name = "2",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
                PosLocation(
                    id = location3.id.toString(),
                    name = "3",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }

        val settingsToAddLocation1 = settings.copy(
            inventorySyncLocations = listOf(
                PosLocation(
                    id = location1.id.toString(),
                ),
            ),
            inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settingsToAddLocation1,
            ),
        )
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(PosLocationInventorySyncMode.SELECTED_LOCATIONS)
            assertThat(inventorySyncLocations).containsExactly(
                PosLocation(
                    id = location1.id.toString(),
                    name = "1",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }

        val settingsToReplaceLocation1ByLocation2and3 = settings.copy(
            inventorySyncLocations = listOf(
                PosLocation(
                    id = location2.id.toString(),
                ),
                PosLocation(
                    id = location3.id.toString(),
                ),
            ),
            inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settingsToReplaceLocation1ByLocation2and3,
            ),
        )
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(PosLocationInventorySyncMode.SELECTED_LOCATIONS)
            assertThat(inventorySyncLocations).containsExactlyInAnyOrder(
                PosLocation(
                    id = location2.id.toString(),
                    name = "2",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
                PosLocation(
                    id = location3.id.toString(),
                    name = "3",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.inventorySyncPosLocations.map { it.external_id })
                .containsExactlyInAnyOrder(
                    location2.id.toString(),
                    location3.id.toString(),
                )
        }

        shopifyClient.deleteLocation(location2.id!!)
        shopifyLocationPullerJobHandler.handle(
            ShopifyLocationPullerJob(
                brandsPosTester.posLinkToken!!,
            ),
        )
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(PosLocationInventorySyncMode.SELECTED_LOCATIONS)
            assertThat(inventorySyncLocations).containsExactlyInAnyOrder(
                PosLocation(
                    id = location3.id.toString(),
                    name = "3",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.inventorySyncPosLocations.map { it.external_id })
                .containsExactly(
                    location3.id.toString(),
                )
        }
        shopifyClient.updateLocation(location3.copy(active = false))
        shopifyLocationPullerJobHandler.handle(
            ShopifyLocationPullerJob(
                brandsPosTester.posLinkToken!!,
            ),
        )
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(PosLocationInventorySyncMode.SELECTED_LOCATIONS)
            assertThat(inventorySyncLocations).isEmpty()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.inventorySyncPosLocations).isEmpty()
        }
    }

    @Test
    fun `cannot add inactive locations for inventory sync`() {
        val activeLocation = shopifyClient.addLocation("1")
        val inactiveLocation = shopifyClient.updateLocation(shopifyClient.addLocation("2").copy(active = false))
        val activeLocationId = activeLocation.id!!.toString()
        val inactiveLocationId = inactiveLocation.id!!.toString()

        brandsPosTester.toggleInventorySyncSetting(true)
        shopifyLocationPullerJobHandler.handle(
            ShopifyLocationPullerJob(
                brandsPosTester.posLinkToken!!,
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncMode).isEqualTo(PosLocationInventorySyncMode.ALL_LOCATIONS)
            assertThat(inventorySyncLocations).containsExactly(
                PosLocation(
                    id = activeLocationId,
                    name = "1",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = settings.copy(
                        inventorySyncLocations = listOf(
                            PosLocation(
                                id = inactiveLocationId,
                            ),
                        ),
                        inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
                    ),
                ),
            )
        }.isBadRequestContaining("Cannot find location for IDs: [$inactiveLocationId]")
    }

    @Test
    fun `can select ACTIVE_LOCATIONS mode for inventory sync`() {
        val activeLocation = shopifyClient.addLocation("1")
        shopifyClient.updateLocation(shopifyClient.addLocation("2").copy(active = false))
        val activeLocationId = activeLocation.id!!.toString()

        brandsPosTester.toggleInventorySyncSetting(true)
        shopifyLocationPullerJobHandler.handle(
            ShopifyLocationPullerJob(
                brandsPosTester.posLinkToken!!,
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settings.copy(
                    inventorySyncMode = PosLocationInventorySyncMode.ACTIVE_LOCATIONS,
                    inventorySyncLocations = listOf(),
                ),
            ),
        )
        with(brandsPosTester.getBrandSettings()) {
            assertThat(inventorySyncLocations).containsExactly(
                PosLocation(
                    id = activeLocationId,
                    name = "1",
                    status = PosLocationStatus.ACTIVE,
                    isFulfillmentService = false,
                ),
            )
        }
    }

    @Test
    fun `does not require inventory sync locations when inventory_sync is false`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = false,
                    inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
                    inventorySyncLocations = listOf(),
                    pushPrices = true,
                ),
            ),
        )
        assertThat(brandsPosTester.getBrandSettings().pushPrices).isTrue()
    }

    @Test
    fun `Cannot add invalid brand inventory sync locations`() {
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        inventorySyncLocations = listOf(PosLocation(id = "invalid_id")),
                        inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
                    ),
                ),
            )
        }.isBadRequestContaining("Cannot find location for IDs: [invalid_id]")
    }

    @Test
    fun `Validate brand link retail and wholesale percentage`() {
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        retail_price_conversion_setting = PriceConversionSetting(percentage = -1),
                        wholesale_price_conversion_setting = PriceConversionSetting(percentage = 101),
                    ),
                ),
            )
        }.isBadRequestContaining("Retail price percentage must be greater than 0")

        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        retail_price_conversion_setting = PriceConversionSetting(percentage = 100),
                        wholesale_price_conversion_setting = PriceConversionSetting(percentage = -1),
                    ),
                ),
            )
        }.isBadRequestContaining("Wholesale price percentage must be greater than 0")

        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        retail_price_conversion_setting = PriceConversionSetting(percentage = 99),
                        wholesale_price_conversion_setting = PriceConversionSetting(percentage = 99),
                    ),
                ),
            )
        }.isBadRequestContaining("One of retail or wholesale price percentage must equal 100")
    }

    @Test
    fun `toggle order cancellation sync setting`() {
        assertThat(brandsPosTester.getSummary().state).isEqualTo(PosLinkState.LINKED)

        // Initially default to FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE for new users
        assertThat(brandsPosTester.getBrandSettings().orderCancellationSyncPreference)
            .isEqualTo(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE)

        brandsPosTester.updateOrderCancellationSyncPreference(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION)
        assertThat(brandsPosTester.getBrandSettings().orderCancellationSyncPreference)
            .isEqualTo(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION)

        brandsPosTester.updateOrderCancellationSyncPreference(OrderCancellationSyncPreference.INTEGRATION_TO_FAIRE)
        assertThat(brandsPosTester.getBrandSettings().orderCancellationSyncPreference)
            .isEqualTo(OrderCancellationSyncPreference.INTEGRATION_TO_FAIRE)

        brandsPosTester.updateOrderCancellationSyncPreference(OrderCancellationSyncPreference.OFF)
        assertThat(brandsPosTester.getBrandSettings().orderCancellationSyncPreference)
            .isEqualTo(OrderCancellationSyncPreference.OFF)

        brandsPosTester.updateOrderCancellationSyncPreference(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE)
        assertThat(brandsPosTester.getBrandSettings().orderCancellationSyncPreference)
            .isEqualTo(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE)
    }

    @Test
    fun `toggle sharing shopify performance data with Faire publishes a job when the value is changed`() {
        assertShareShopifyPerformanceDataWithFaire(false)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        // not set -> false publishes a job
                        shareShopifyPerformanceDataWithFaire = false,
                    ),
                ),
            ),
        )
        assertShareShopifyPerformanceDataWithFaire(false)
        assertShopifyCollectionJobsPublished(1)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        // false -> true publishes a job
                        shareShopifyPerformanceDataWithFaire = true,
                    ),
                ),
            ),
        )
        assertShareShopifyPerformanceDataWithFaire(true)
        assertShopifyCollectionJobsPublished(1)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        // true -> true takes no action
                        shareShopifyPerformanceDataWithFaire = true,
                    ),
                ),
            ),
        )
        assertShareShopifyPerformanceDataWithFaire(true)
        assertShopifyCollectionJobsPublished(0)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        // true -> false publishes a job
                        shareShopifyPerformanceDataWithFaire = false,
                    ),
                ),
            ),
        )
        assertShareShopifyPerformanceDataWithFaire(false)
        assertShopifyCollectionJobsPublished(1)
    }

    private fun assertShareShopifyPerformanceDataWithFaire(expectedShare: Boolean) {
        assertThat(brandsPosTester.getBrandSettings().shopify_settings!!.shareShopifyPerformanceDataWithFaire)
            .isEqualTo(expectedShare)
    }

    private fun assertShopifyCollectionJobsPublished(expectedCount: Int) {
        assertThat(jobPublisher.takePublishedJobs<CreateOrDeleteShopifyCollectionForPerformanceTrackingJob>())
            .hasSize(expectedCount)
    }

    @Test
    fun `update shopify selling method setting`() {
        val brandLinkId = brandsPosTester.getBrandLinkId()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.UNIT)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isNull()
        }

        val caseUpdateTime = clock.currentInstant()
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE, caseUpdateTime)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.CASE)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(caseUpdateTime)
        }

        clock.advance(1, TimeUnit.DAYS)
        val mixedUpdateTime = clock.currentInstant()
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.MIXED, mixedUpdateTime)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.MIXED)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(mixedUpdateTime)
        }

        clock.advance(1, TimeUnit.DAYS)
        val unitUpdateTime = clock.currentInstant()
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.UNIT, unitUpdateTime)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.UNIT)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(unitUpdateTime)
        }
    }

    @Test
    fun `update selling method via updateBrandSettings when feature toggle is enabled`() {
        // Initially UNIT with no timestamp
        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.UNIT)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isNull()
        }

        // Update to CASE
        val updateToCaseTime = clock.currentInstant()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.CASE)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.CASE)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(updateToCaseTime)
        }

        // Update to MIXED
        clock.advance(1, TimeUnit.DAYS)
        val updateToMixedTime = clock.currentInstant()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.MIXED),
            ),
        )

        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.MIXED)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.MIXED)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(updateToMixedTime)
        }

        // Update back to UNIT
        clock.advance(1, TimeUnit.DAYS)
        val updateToUnitTime = clock.currentInstant()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.UNIT),
            ),
        )

        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.UNIT)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.UNIT)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(updateToUnitTime)
        }
    }

    @Test
    fun `response from updateBrandSettings reflects updated selling method when feature toggle is enabled`() {
        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.UNIT)

        val response = brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        assertThat(response.sellingMethod).isEqualTo(SellingMethod.CASE)

        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.CASE)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.CASE)
        }
    }

    @Test
    fun `changing selling method with inventory sync enabled publishes inventory job`() {
        brandsPosTester.toggleInventorySyncSetting(true)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        // Update selling method to CASE
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        // Should publish inventory job
        val inventoryJobs = jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        assertThat(inventoryJobs).hasSize(1)
        assertThat(inventoryJobs.first().syncAll).isTrue()
    }

    @Test
    fun `changing selling method with price sync enabled publishes price job`() {
        brandsPosTester.togglePushPrices(true)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()

        // Update selling method to CASE
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        // Should publish price job
        val priceJobs = jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()
        assertThat(priceJobs).hasSize(1)
        assertThat(priceJobs.first().pushPricesOnlyIfPriceSyncIsOn).isFalse()
    }

    @Test
    fun `changing selling method with both syncs enabled publishes both jobs`() {
        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.togglePushPrices(true)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()

        // Update selling method to CASE
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        // Should publish both jobs
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).hasSize(1)
        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).hasSize(1)
    }

    @Test
    fun `changing selling method with syncs disabled does not publish jobs`() {
        brandsPosTester.toggleInventorySyncSetting(false)
        brandsPosTester.togglePushPrices(false)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()

        // Update selling method to CASE
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        // Should not publish any jobs
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).isEmpty()
    }

    @Test
    fun `selling method change to same value does not publish jobs`() {
        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.togglePushPrices(true)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()

        // Update selling method to UNIT (same as current)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.UNIT),
            ),
        )

        // Should not publish any jobs since value didn't change
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).isEmpty()
    }

    @Test
    fun `update selling method with SELLING_METHOD_UNKNOWN throws BadRequestException`() {
        // Attempt to update with SELLING_METHOD_UNKNOWN
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.SELLING_METHOD_UNKNOWN),
                ),
            )
        }.hasMessageContaining("New selling method cannot be")

        // Verify the value didn't change
        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.UNIT)
    }

    @Test
    fun `updating settings persists selling method when timestamp is null and selling method is explicitly provided`() {
        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.UNIT)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isNull()
        }

        val updateTime = clock.currentInstant()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    sellingMethod = SellingMethod.UNIT,
                ),
            ),
        )

        assertThat(brandsPosTester.getBrandSettings().sellingMethod).isEqualTo(SellingMethod.UNIT)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(DbBrandLink.ShopifySellingMethod.UNIT)
            assertThat(dbBrandLink.shopifySellingMethodUpdatedAt).isEqualTo(updateTime)
        }
    }

    @Test
    fun `allows update to FAIRE_TO_INTEGRATION without shipping check`() {
        // FAIRE_TO_INTEGRATION doesn't require fixed-rate shipping zones

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION,
                ),
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.fulfillmentSyncPreference).isEqualTo(FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION)
    }

    @Test
    fun `allows update to INTEGRATION_TO_FAIRE when has fixed-rate shipping zones`() {
        testSetupHelper.createBrandShippingZone(brandsPosTester.brandToken)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
                ),
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.fulfillmentSyncPreference).isEqualTo(FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
    }

    @Test
    fun `allows update to BIDIRECTIONAL when has fixed-rate shipping zones`() {
        testSetupHelper.createBrandShippingZone(brandsPosTester.brandToken)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
                ),
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.fulfillmentSyncPreference).isEqualTo(
            FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
        )
    }

    @Test
    @Requirement("SCS-1-2")
    fun `rejects update to INTEGRATION_TO_FAIRE when no fixed-rate shipping zones`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
                    ),
                ),
            )
        }.isUnwrappedTypedServiceException<FulfillmentSyncException, _>(
            FulfillmentSyncException.Type.FULFILLMENT_SYNC_REQUIRES_FIXED_RATE_SHIPPING_ZONES,
        ).satisfies { exception ->
            val msg = (exception as FulfillmentSyncException).localizedMessage!!
            assertThat(msg.localizationKey)
                .isEqualTo("integration_app_exception.fulfillment_sync_requires_fixed_rate_shipping_zones")
            val url = msg.formatArgs.firstOrNull()?.toString() ?: ""
            assertThat(url).contains("/brand-portal/marketplace/shipping")
            val expectedEnglishMessage =
                "At least one fixed-rate shipping zone must be configured. Configure shipping zones here: $url"
            assertThat(stringTranslator.get(msg.localizationKey, *msg.formatArgs))
                .isEqualTo(expectedEnglishMessage)
        }
    }

    @Test
    @Requirement("SCS-1-2")
    fun `rejects update to BIDIRECTIONAL when no fixed-rate shipping zones`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014, false)
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
                    ),
                ),
            )
        }.isUnwrappedTypedServiceException<FulfillmentSyncException, _>(
            FulfillmentSyncException.Type.FULFILLMENT_SYNC_REQUIRES_FIXED_RATE_SHIPPING_ZONES,
        ).satisfies { exception ->
            val msg = (exception as FulfillmentSyncException).localizedMessage!!
            assertThat(msg.localizationKey)
                .isEqualTo("integration_app_exception.fulfillment_sync_requires_fixed_rate_shipping_zones")
            val url = msg.formatArgs.firstOrNull()?.toString() ?: ""
            assertThat(url).contains("/brand-portal/marketplace/shipping")
            val expectedEnglishMessage =
                "At least one fixed-rate shipping zone must be configured. Configure shipping zones here: $url"
            assertThat(stringTranslator.get(msg.localizationKey, *msg.formatArgs))
                .isEqualTo(expectedEnglishMessage)
        }
    }

    @Test
    @Requirement("SCS-2-2")
    fun `saves both Shopify to Faire preferences without fixed rate zones when cost sync enabled`() {
        for (preference in listOf(
            FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
            FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
        )) {
            val result = brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(fulfillmentSyncPreference = preference),
                ),
            )
            assertThat(result.fulfillmentSyncPreference).isEqualTo(preference)
        }
    }

    @Test
    fun `ignores validation when preference not actually changing`() {
        testSetupHelper.createBrandShippingZone(brandsPosTester.brandToken)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
                ),
            ),
        )

        // Updating to the same preference should NOT re-validate
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
                ),
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.fulfillmentSyncPreference).isEqualTo(FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
    }

    @ParameterizedTest(name = "GET returns expected value when fulfillmentSyncPreference is {0}")
    @MethodSource("fulfillmentSyncPreferenceGetCases")
    fun `GET returns expected fulfillmentSyncPreference`(storedPreference: FulfillmentSyncPreference) {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)

        testSetupHelper.createBrandShippingZone(brandsPosTester.brandToken)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(fulfillmentSyncPreference = storedPreference),
            ),
        )

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.fulfillmentSyncPreference).isEqualTo(storedPreference)
    }

    companion object {
        @JvmStatic
        fun fulfillmentSyncPreferenceGetCases(): Stream<Arguments> = Stream.of(
            Arguments.of(FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF),
            Arguments.of(FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION),
            Arguments.of(FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE),
            Arguments.of(FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE),
        )
    }

    @Test
    fun `update priceSyncPreferenceSelection maps 3 selections to 2 ongoing sync behaviors`() {
        for (selection in listOf(PRICE_SYNC_DEFAULT_SYNCING, PRICE_SYNC_PRESERVE_MARGIN_SYNCING)) {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = selection),
                ),
            )
            transactor.callPrimaryReadOnly { session ->
                val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
                assertThat(dbBrandLink.ongoingPriceSyncBehavior)
                    .isEqualTo(DbBrandLink.OngoingPriceSyncBehavior.PRESERVE_MARGIN_SYNCING)
            }
        }

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.ongoingPriceSyncBehavior)
                .isEqualTo(DbBrandLink.OngoingPriceSyncBehavior.SOT_ONLY_SYNCING)
        }
    }

    @Test
    fun `push all prices with SOT_ONLY_SYNCING preserves margin`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )
        jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(),
                repushAllPrices = true,
                preserveMarginOnFaire = true,
            ),
        )

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().marginToPreserveOnFaire).isNotNull()
    }

    @Test
    fun `push all prices with PRICE_SYNC_DEFAULT_SYNCING does not preserve margin`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_DEFAULT_SYNCING),
                repushAllPrices = true,
                preserveMarginOnFaire = true,
            ),
        )

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().marginToPreserveOnFaire).isNull()
    }

    @Test
    fun `push all prices with PRESERVE_MARGIN_SYNCING preserves margin`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_PRESERVE_MARGIN_SYNCING),
            ),
        )
        jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(),
                repushAllPrices = true,
                preserveMarginOnFaire = true,
            ),
        )

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().marginToPreserveOnFaire).isNotNull()
    }

    private fun updateDefaultQuantities(defaultCaseSize: Int, defaultMinOrderQuantity: Int?) {
        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(defaultCaseSize = defaultCaseSize, defaultMinOrderQuantity = defaultMinOrderQuantity)
        }
    }

    private fun assertDefaultPriceConversionSettings(settings: RetailerPosBrandLinkSettings) {
        with(settings) {
            assertThat(retail_price_conversion_setting!!.percentage).isEqualTo(100)
            assertThat(wholesale_price_conversion_setting!!.percentage).isEqualTo(50)
        }
    }
}

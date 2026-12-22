package com.faire.shop_integration.syncpos.shopify

import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.shopify.ShopifyLocation
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.SeededProducts
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.TestPosSyncEventListener
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandShopifyInventoryPushByCaseSizingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var posSyncEventListener: TestPosSyncEventListener

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var location: ShopifyLocation

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleInventorySyncSetting(syncInventory = true)
        shopifyWebhookService.toggleWebhooks(enable = true)
        brandToken = brandsPosTester.brandToken
        location = shopifyClient.getPageOfLocations(previousResponse = null).response.locations[0]

        clock.advance(1, TimeUnit.HOURS)
        posSyncEventListener.clearTrackedEvents()
    }

    @Test
    fun `inventory update multiplies inventory by case sizing when setting enabled - legacy toggle path`() {
        nullOutShopifySellingMethodUpdatedAt()
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617, true)

        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 6L)
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyInventoryItemId = testProducts.shopifyProducts.single().variants.single().inventoryItemId!!

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 0)),
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 10)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 60)),
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 12)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 72)),
        )

        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617, false)

        updateShopifyInventoryLevels(shopifyInventoryItemId, 5)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 5)),
        )
    }

    @Test
    fun `push inventory when multiple faire options match to single Shopify option - legacy toggle path`() {
        nullOutShopifySellingMethodUpdatedAt()
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617, true)

        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 5)
        val faireOptionToken0 = testProducts.faireProducts.single().options.single().token!!
        val shopifyProducts = testProducts.shopifyProducts

        // Link multiple faire options with same shopify option
        clock.advance(1, TimeUnit.DAYS)
        val shopifyProduct = shopifyProducts[0]
        val internalProduct = productBuilderProvider.get()
            .setName("Brand New Faire Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(8L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = shopifyProduct.variants[0].sku,
            ) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            productOptionToken = internalProduct.options[0].token!!.toToken(),
            externalOptionId = shopifyProduct.variants[0].id!!.toString(),

            allowCrossProductMatch = true,
        )

        updateShopifyInventoryLevels(shopifyProduct.variants[0].inventoryItemId!!, 3L)

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsAllEntriesOf(
            mapOf(
                Pair(faireOptionToken0, 15), // 5 x 3
                Pair(internalProduct.options[0].token!!, 24), // 8 x 3
            ),
        )
    }

    private fun setupMatchedProductWithUnitMultiplier(unitMultiplier: Long): SeededProducts {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProductToken = testProducts.faireProducts.single().token!!.toToken<PRODUCT>()

        serviceEventFixture.updateProduct(faireProductToken) { it.copy(unitMultiplier = unitMultiplier) }
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        return testProducts
    }

    @Test
    fun `inventory update with UNIT selling method does not multiply by case size`() {
        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 6L)
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyInventoryItemId = testProducts.shopifyProducts.single().variants.single().inventoryItemId!!

        setShopifySellingMethod(SellingMethod.UNIT)

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 0)),
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 10)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 10)),
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 12)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 12)),
        )
    }

    @Test
    fun `inventory update with CASE selling method multiplies by case size`() {
        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 6L)
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyInventoryItemId = testProducts.shopifyProducts.single().variants.single().inventoryItemId!!

        setShopifySellingMethod(SellingMethod.CASE)

        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 0)),
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 10)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 60)),
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 12)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 72)),
        )
    }

    @Test
    fun `switching from CASE to UNIT stops multiplication`() {
        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 6L)
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyInventoryItemId = testProducts.shopifyProducts.single().variants.single().inventoryItemId!!

        setShopifySellingMethod(SellingMethod.CASE)

        updateShopifyInventoryLevels(shopifyInventoryItemId, 10)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 60)),
        )

        setShopifySellingMethod(SellingMethod.UNIT)

        updateShopifyInventoryLevels(shopifyInventoryItemId, 12)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 12)),
        )
    }

    @Test
    fun `MIXED mode uses unit multiplier for inventory multiplication`() {
        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 6L)
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyInventoryItemId = testProducts.shopifyProducts.single().variants.single().inventoryItemId!!

        setShopifySellingMethod(SellingMethod.MIXED)

        updateShopifyInventoryLevels(shopifyInventoryItemId, 5)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 30)), // 5 × 6 (unit multiplier)
        )

        updateShopifyInventoryLevels(shopifyInventoryItemId, 3)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 18)), // 3 × 6 (unit multiplier)
        )
    }

    @Test
    fun `CASE mode uses unit multiplier`() {
        val testProducts = setupMatchedProductWithUnitMultiplier(unitMultiplier = 6L)
        val faireOptionToken = testProducts.faireProducts.single().options.single().token!!
        val shopifyInventoryItemId = testProducts.shopifyProducts.single().variants.single().inventoryItemId!!

        setShopifySellingMethod(SellingMethod.CASE)

        updateShopifyInventoryLevels(shopifyInventoryItemId, 5)
        assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(Pair(faireOptionToken, 30)), // 5 × 6 (unit multiplier)
        )
    }

    private fun setShopifySellingMethod(sellingMethod: SellingMethod) {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = sellingMethod),
            ),
        )
        clock.advance(1, TimeUnit.SECONDS)
    }

    private fun updateShopifyInventoryLevels(shopifyInventoryItemId: Long, availableQuantity: Long) {
        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyInventoryItemId,
            available = availableQuantity,
            locationId = location.id!!,
        )
        shopifyWebhookService.flushWebhookQueue()
    }

    private fun nullOutShopifySellingMethodUpdatedAt() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            dbBrandLink.shopifySellingMethodUpdatedAt = null
            session.update(dbBrandLink)
        }
    }
}

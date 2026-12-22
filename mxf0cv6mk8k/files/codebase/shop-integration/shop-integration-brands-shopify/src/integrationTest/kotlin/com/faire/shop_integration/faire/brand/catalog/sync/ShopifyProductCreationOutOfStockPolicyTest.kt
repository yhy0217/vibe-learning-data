package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.shopify.ShopifyInventoryPolicyResolver.REST_INVENTORY_POLICY_CONTINUE
import com.faire.shop_integration.syncpos.shopify.ShopifyInventoryPolicyResolver.REST_INVENTORY_POLICY_DENY
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ShopifyProductCreationOutOfStockPolicyTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `creates the product selling when out of stock when every variant continues and the brand opted in`() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }

        importProductWithInventoryPolicy(REST_INVENTORY_POLICY_CONTINUE)

        assertThat(createdProductAllowSalesWhenOutOfStock()).isTrue()
    }

    @Test
    fun `creates the product not selling when out of stock when a variant denies and the brand opted in`() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }

        importProductWithInventoryPolicy(REST_INVENTORY_POLICY_DENY)

        assertThat(createdProductAllowSalesWhenOutOfStock()).isFalse()
    }

    @Test
    fun `leaves the policy unset when the brand has not opted in`() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }
        importProductWithInventoryPolicy(REST_INVENTORY_POLICY_CONTINUE)

        assertThat(createdProductAllowSalesWhenOutOfStock()).isNull()
    }

    @Test
    fun `leaves the policy unset when the rollout flag is off`() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)

        importProductWithInventoryPolicy(REST_INVENTORY_POLICY_CONTINUE)

        assertThat(createdProductAllowSalesWhenOutOfStock()).isNull()
    }

    private fun importProductWithInventoryPolicy(inventoryPolicy: String) {
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(
            id = 123,
            variantUpdatedAt = clock.currentInstant().toString(),
        )
        shopifyClient.addProduct(
            shopifyProduct.copy(variants = shopifyProduct.variants.map { it.copy(inventoryPolicy = inventoryPolicy) }),
            enrich = true,
        )
        brandsPosTester.runShopifyProductPullTasks()
    }

    private fun createdProductAllowSalesWhenOutOfStock(): Boolean? {
        return brandFaireInternalClient.getProductCreationRequests().single().product!!.allowSalesWhenOutOfStock
    }
}

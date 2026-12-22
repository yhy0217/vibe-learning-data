package com.faire.shop_integration.faire.brand.sync.out_of_stock_policy

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.shopify.ShopifyInventoryPolicyResolver.REST_INVENTORY_POLICY_CONTINUE
import com.faire.shop_integration.syncpos.shopify.ShopifyInventoryPolicyResolver.REST_INVENTORY_POLICY_DENY
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class FaireProductOutOfStockPolicySyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var shopifyProduct: ShopifyProduct

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }
        shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )
        brandsPosTester.runShopifyProductPullTasks()
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
    }

    @Test
    fun `opting in pushes the stored policy of existing products`() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }

        val optInRequest = takeOutOfStockPolicyRequests().single()
        assertThat(optInRequest.product!!.allowSalesWhenOutOfStock).isFalse()
        assertThat(optInRequest.product!!.updateMask!!.paths).containsExactly("allowSalesWhenOutOfStock")
    }

    @Test
    fun `pushes only the aggregated policy when a variant policy changes, without content sync`() {
        optInToOutOfStockPolicySync()

        updateShopifyInventoryPolicy(REST_INVENTORY_POLICY_CONTINUE)

        val continueRequest = takeOutOfStockPolicyRequests().single()
        assertThat(continueRequest.product!!.allowSalesWhenOutOfStock).isTrue()
        assertThat(continueRequest.product!!.updateMask!!.paths).containsExactly("allowSalesWhenOutOfStock")

        updateShopifyInventoryPolicy(REST_INVENTORY_POLICY_DENY)

        assertThat(takeOutOfStockPolicyRequests().single().product!!.allowSalesWhenOutOfStock).isFalse()
    }

    @Test
    fun `does not push when the brand has not opted in`() {
        updateShopifyInventoryPolicy(REST_INVENTORY_POLICY_CONTINUE)

        assertThat(takeOutOfStockPolicyRequests()).isEmpty()
    }

    @Test
    fun `does not push when the rollout flag is off`() {
        optInToOutOfStockPolicySync()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)

        updateShopifyInventoryPolicy(REST_INVENTORY_POLICY_CONTINUE)

        assertThat(takeOutOfStockPolicyRequests()).isEmpty()
    }

    @Test
    fun `does not push when a variant changes without a policy change`() {
        optInToOutOfStockPolicySync()

        clock.advance(Duration.ofMinutes(1))
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(variants = shopifyProduct.variants.map { it.copy(price = "99.00") }),
            )
        }

        assertThat(takeOutOfStockPolicyRequests()).isEmpty()
    }

    private fun optInToOutOfStockPolicySync() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }
        takeOutOfStockPolicyRequests()
    }

    private fun updateShopifyInventoryPolicy(inventoryPolicy: String) {
        clock.advance(Duration.ofMinutes(1))
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(variants = shopifyProduct.variants.map { it.copy(inventoryPolicy = inventoryPolicy) }),
            )
        }
    }

    private fun takeOutOfStockPolicyRequests(): List<UpdateProductRequest> {
        return catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .filter { it.product?.updateMask?.paths?.contains("allowSalesWhenOutOfStock") == true }
    }
}

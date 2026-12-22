package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetShopifyProductTagsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false, // doesn't apply to integrations with product auto-sync since they can't manually import products
        )
    }

    @Test
    fun `throws error when not linked`() {
        brandsPosTester.unlinkPos()

        assertThatThrownBy {
            brandsPosTester.getShopifyProductTags()
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `returns correct product tags in sorted order`() {
        // Setup Shopify Products with different tags, some with duplicates.
        val toBeDeletedId = 8L
        val shopifyProducts = listOf(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 0, tags = "haha, hihi, hehe"),
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "lol, haha"),
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "Nanana, lol"),
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, tags = "hihi, Blah"),
            TestShopifyProducts.buildShopifyProductWithConditions(id = 4, tags = "invalid-no-image", productImageMissing = true),
            TestShopifyProducts.buildShopifyProductWithConditions(id = 5, tags = "invalid-no-price", productOptionPricesMissing = true),
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 6,
                tags = "invalid-no-positive-price",
                pricesHaveNonPositiveValues = true,
            ),
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 7,
                tags = "invalid-currency-mismatch",
                pricesMismatchBrandCurrency = true,
            ),
            TestShopifyProducts.buildShopifyProductWithConditions(id = toBeDeletedId, tags = "Blah, to-be-deleted"),
        )
        val toBeArchivedShopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(id = 30, tags = "to-be-archived")
        val toBeDraftShopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(id = 31, tags = "to-be-draft")
        val allShopifyProducts = shopifyProducts + toBeArchivedShopifyProduct + toBeDraftShopifyProduct
        allShopifyProducts.map { shopifyClient.addProduct(it) }

        shopifyIntegrationTester.runPullTasks()

        assertThat(brandsPosTester.getShopifyProductTags().tags).containsExactly(
            "Blah",
            "haha",
            "hehe",
            "hihi",
            "lol",
            "Nanana",
            "to-be-archived",
            "to-be-deleted",
            "to-be-draft",
        )

        // Delete / Draft / Archive product; Remove tags "to-be-..."
        clock.advance(1, TimeUnit.DAYS)
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, toBeDeletedId)
        shopifyClient.updateProduct(toBeArchivedShopifyProduct.copy(status = ShopifyProduct.Status.archived))
        shopifyClient.updateProduct(toBeDraftShopifyProduct.copy(status = ShopifyProduct.Status.draft))
        shopifyIntegrationTester.runPullTasks()

        assertThat(brandsPosTester.getShopifyProductTags().tags).containsExactly(
            "Blah",
            "haha",
            "hehe",
            "hihi",
            "lol",
            "Nanana", // no "to-be-..." tags
        )
    }

    @Test
    fun `returns unique tags`() {
        repeat(101) { index ->
            shopifyClient.addProduct(TestShopifyProducts.buildShopifyProductWithConditions(id = index.toLong() + 1, tags = "haha"))
        }
        shopifyIntegrationTester.runPullTasks()

        assertThat(brandsPosTester.getShopifyProductTags().tags).containsExactly("haha")
    }
}

package com.faire.shop_integration.link.internal

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shopify.ShopifyProduct
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class InternalShopifyProductCountBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().buildBrandTester()
    }

    @Test
    fun `missing or invalid token returns a bad request`() {
        assertThatCode {
            brandsPosTester.getShopifyProductCount(null)
        }.isBadRequest("Brand token missing")

        assertThatCode {
            brandsPosTester.getShopifyProductCount("r_1")
        }.isBadRequest("r_1 is not a valid BRAND token")
    }

    @Test
    fun `brand without shopify link return null product count`() {
        val notLinkedTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().skipLinking().buildBrandTester()
        assertThat(notLinkedTester.getShopifyProductCount()).isNull()
    }

    @Test
    fun `brand with no shopify products return zero product count`() {
        assertThat(brandsPosTester.getShopifyProductCount()).isEqualTo(0)
    }

    @Test
    fun `brand with shopify products return published undeleted product count`() {
        shopifyClient.createProduct(TestShopifyProductFactory.buildShopifyProduct(1))
        shopifyClient.createProduct(TestShopifyProductFactory.buildShopifyProduct(2))
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, 2)
        shopifyClient.createProduct(TestShopifyProductFactory.buildShopifyProduct(productIndex = 3, status = ShopifyProduct.Status.draft))
        brandsPosTester.runShopifyProductPullTasks()

        assertThat(brandsPosTester.getShopifyProductCount()).isEqualTo(1)
    }

    @Test
    fun `brand with unlinked shopify returns null product count`() {
        shopifyClient.createProduct(TestShopifyProductFactory.buildShopifyProduct(1))
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.unlinkPos()

        assertThat(brandsPosTester.getShopifyProductCount()).isNull()
    }
}

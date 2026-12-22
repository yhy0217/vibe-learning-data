package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class BrandProductStatusSyncEventListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandPosTester: BrandsPosTester

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @BeforeEach
    fun setUp() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `relisting a product on shopify should build matches first and run publish job`() {
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = PUBLISHED) }

        val shopifyProduct = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(brandPosTester)
            .shopifyProduct

        val publishedProduct = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id).single()
        assertThat(publishedProduct.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(shopifyProduct.id!!.toLong())
        }

        val unlistedProduct = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id).single()
        assertThat(unlistedProduct.lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.listProduct(shopifyProduct.id!!.toLong())
        }

        val relistedProduct = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id).single()
        assertThat(relistedProduct.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
    }
}

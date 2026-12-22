package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.shopify_sales_channel.UnlistFaireProductJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.UnlistFaireProductJob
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class UnlistFaireProductTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var unlistFaireProductJobHandler: UnlistFaireProductJobHandler

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `should still run job if Faire product is a draft`() {
        val productToken = setShopifyAndFaireProductAndReturnProductToken(DRAFT)

        assertThat(brandFaireInternalClient.getAllProducts(brandToken.id).single().lifecycleState).isEqualTo(
            Product.LifecycleState.DRAFT,
        )

        val jobRun = unlistFaireProductJobHandler.handle(UnlistFaireProductJob(identifierToken = productToken))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(brandFaireInternalClient.getAllProducts(brandToken.id).single().lifecycleState).isEqualTo(
            Product.LifecycleState.DRAFT,
        )
    }

    @Test
    fun `job will set a published product to UNPUBLISHED`() {
        val productToken = setShopifyAndFaireProductAndReturnProductToken(PUBLISHED)

        assertThat(brandFaireInternalClient.getAllProducts(brandToken.id).single().lifecycleState).isEqualTo(
            Product.LifecycleState.PUBLISHED,
        )

        val jobRun = unlistFaireProductJobHandler.handle(UnlistFaireProductJob(identifierToken = productToken))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(brandFaireInternalClient.getAllProducts(brandToken.id).single().lifecycleState).isEqualTo(
            Product.LifecycleState.UNPUBLISHED,
        )
    }

    private fun setShopifyAndFaireProductAndReturnProductToken(
        lifecycleState: ProductCreationLifecycleState,
    ): Token<PRODUCT> {
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(id = 123)
        shopifyClient.addProduct(shopifyProduct, enrich = true)
        createBrandCatalogImport(lifecycleState)
        return brandFaireInternalClient.getAllProducts(brandToken.id).single().token!!.toToken()
    }

    private fun createBrandCatalogImport(lifecycleState: ProductCreationLifecycleState): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = ALL_PRODUCTS,
            productCreationLifecycleState = lifecycleState,
        )
        return brandsPosTester.createBrandCatalogImport(brandCatalogImport).token!!.toToken()
    }
}

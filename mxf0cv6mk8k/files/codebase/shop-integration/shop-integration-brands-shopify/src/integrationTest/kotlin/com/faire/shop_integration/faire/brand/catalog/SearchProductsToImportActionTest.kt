package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.SearchPosProductSummary
import com.faire.shop_integration.SearchPosProductVariantSummary
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Proves the `search-products-to-import` ingress point (auth, [com.faire.shop_integration.faire.brand.BrandLinkScoping]
 * resolution, and response serialization) wires correctly end to end. The search/filter/pagination business logic
 * this endpoint delegates to is owned by [com.faire.shop_integration.match.CatalogItemSearchService] and is covered
 * directly by `CatalogItemSearchServiceTest`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class SearchProductsToImportActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var shopifyClient: FakeShopifyClient
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var expectedProduct: SearchPosProductSummary

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        shopifyClient = brandsPosTester.getShopifyClient()

        shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 0, numberOfVariants = 1))
        expectedProduct = SearchPosProductSummary(
            externalId = shopifyProduct.id?.toString(),
            name = shopifyProduct.title,
            imageUrl = shopifyProduct.images.first().src,
            variants = listOf(
                SearchPosProductVariantSummary(
                    externalId = shopifyProduct.variants.first().id!!.toString(),
                    name = shopifyProduct.variants.first().title,
                    sku = shopifyProduct.variants.first().sku,
                ),
            ),
        )

        taskRunner.runTask<ShopifyProductPullerTask>()
    }

    @Test
    fun `searchPosProducts returns the brand's importable products from Shopify`() {
        val response = brandsPosTester.searchPosProducts()

        assertThat(response.products).containsExactly(expectedProduct)
        assertThat(response.totalProducts).isEqualTo(1)
        assertThat(response.totalProductVariants).isEqualTo(1)
    }
}

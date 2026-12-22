package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.time.TestClock
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.GetPosProductsResponse
import com.faire.shop_integration.IncludeLinkState
import com.faire.shop_integration.faire.brand.admin.AdminGetBrandPosProductsAction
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminGetBrandPosProductsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var adminGetBrandPosProductsAction: AdminGetBrandPosProductsAction

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken.id.toToken()
    }

    @Test
    fun `get pos products populates pos products proto fields correctly`() {
        shopifyClient.createProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 123,
                numberOfVariants = 2,
                tags = "a, b",
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val response = getPosProducts(
            brandToken = brandToken,
        )

        val posProduct = response.posProducts.single()
        with(posProduct) {
            assertThat(externalId).isEqualTo("123")
            assertThat(name).isEqualTo("Product Title 123")
            assertThat(description).isEqualTo("Description")
            assertThat(externalUpdatedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(tags.count()).isEqualTo(2)
        }
        with(posProduct.images.single()) {
            assertThat(sequence).isEqualTo(0)
            assertThat(url).startsWith("http://www.example.com/")
        }
    }

    @Test
    fun `get pos products populates option proto fields correctly`() {
        shopifyClient.createProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 123,
                numberOfVariants = 2,
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val response = getPosProducts(
            brandToken = brandToken,
        )

        with(response.posProducts.single().options) {
            assertThat(count()).isEqualTo(2)
            val productOptionOne = single { it.name == "Color 123 - 1" }
            assertThat(productOptionOne.weight).isEqualTo(Weight(1.0, MassUnit.POUNDS))
            assertThat(productOptionOne.prices.single()).isEqualToUSD(10_00L)
            val productOptionTwo = single { it.name == "Color 123 - 2" }
            assertThat(productOptionTwo.weight).isEqualTo(Weight(1.0, MassUnit.POUNDS))
            assertThat(productOptionTwo.prices.single()).isEqualToUSD(10_00L)
        }
    }

    @Test
    fun `get pos products populates option match proto fields correctly`() {
        shopifyClient.createProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 123,
                numberOfVariants = 2,
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val response = getPosProducts(
            brandToken = brandToken,
        )

        val posProductOptions = response.posProducts.single().options
        val productOptionOne = posProductOptions.single { it.name == "Color 123 - 1" }
        assertThat(productOptionOne.match!!.sku).isEqualTo(productOptionOne.sku)
        with(productOptionOne.match!!) {
            assertThat(product_name).isEqualTo("Product Title 123")
            assertThat(product_option_name).isEqualTo("Color 123 - 1")
            assertThat(matchStatus).isEqualTo(MATCHED)
        }

        val productOptionTwo = posProductOptions.single { it.name == "Color 123 - 2" }
        assertThat(productOptionTwo.match!!.sku).isEqualTo(productOptionTwo.sku)
        with(productOptionTwo.match!!) {
            assertThat(product_name).isEqualTo("Product Title 123")
            assertThat(product_option_name).isEqualTo("Color 123 - 2")
            assertThat(matchStatus).isEqualTo(MATCHED)
        }
    }

    @Test
    fun `match is present when the faire product is deleted on faire`() {
        shopifyClient.createProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 123,
                numberOfVariants = 2,
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProducts.first().token!!.toToken(),
        )
        brandsPosTester.runFaireBrandPullTasks()

        val response = getPosProducts(
            brandToken = brandToken,
        )

        val posProduct = response.posProducts.single()
        with(posProduct) {
            assertThat(name).isEqualTo("Product Title 123")
            assertThat(externalId).isEqualTo("123")
        }
        with(posProduct.options) {
            assertThat(count()).isEqualTo(2)
            assertThat(this).allSatisfy { option ->
                assertThat(option.match!!.matchStatus).isEqualTo(DELETED_FROM_FAIRE)
            }
        }
    }

    @Test
    fun `option match result is null when no match was made`() {
        optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfUnmatchedVariants = 1,
        )

        brandsPosTester.runShopifyProductPullTasks()

        val posProductOptions = getPosProducts(
            brandToken = brandToken,
        ).posProducts.single().options

        assertThat(posProductOptions.single { it.match == null }).isNotNull()
    }

    @Test
    fun `only deleted products are returned when onlyIncludeDeleted is set to true`() {
        val shopifyProductToDelete = ShopifyProduct(111)
        val shopifyProductNotDeleted = ShopifyProduct(222)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProductToDelete)
            shopifyClient.createProduct(shopifyProductNotDeleted)
        }

        shopifyWebhookService.withWebhooks {
            shopifyClient.unlistProduct(shopifyProductToDelete.id!!)
        }

        val result = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = true,
        )
        assertThat(result.posProducts.single().externalId).isEqualTo(shopifyProductToDelete.id.toString())
    }

    @Test
    fun `deleted products are not returned when onlyIncludeDeleted is set to false`() {
        val shopifyProductToDelete = ShopifyProduct(111)
        val shopifyProductNotDeleted = ShopifyProduct(222)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProductToDelete)
            shopifyClient.createProduct(shopifyProductNotDeleted)
        }

        shopifyWebhookService.withWebhooks {
            shopifyClient.unlistProduct(shopifyProductToDelete.id!!)
        }

        val result = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = false,
        )
        assertThat(result.posProducts.single().externalId).isEqualTo(shopifyProductNotDeleted.id.toString())
    }

    @Test
    fun `get pos products falls back to default parameters when not passed in`() {
        shopifyClient.createProduct(ShopifyProduct())
        brandsPosTester.runShopifyProductPullTasks()

        val result = getPosProducts(
            brandToken = brandToken,
            query = null,
            page = null,
            pageSize = null,
            onlyIncludeDeleted = null,
        )

        with(result.paginationData!!) {
            assertThat(pageSize).isEqualTo(20) // default page size is 20
            assertThat(pageNumber).isEqualTo(1) // default page number is 1
        }
    }

    @Test
    fun `page number input is validated`() {
        val responseNegativePageInput = getPosProducts(
            brandToken = brandToken,
            page = -1,
        )
        // enforces minimum page number of 1
        assertThat(responseNegativePageInput.paginationData!!.pageNumber).isEqualTo(1)
    }

    @Test
    fun `page size input is validated`() {
        val responseNegativePageSize = getPosProducts(
            brandToken = brandToken,
            pageSize = -1,
        )
        // enforces minimum page size of 1
        assertThat(responseNegativePageSize.paginationData!!.pageSize).isEqualTo(1)

        val largePageSize = getPosProducts(
            brandToken = brandToken,
            pageSize = 500,
        )
        // enforces maximum page size of 300
        assertThat(largePageSize.paginationData!!.pageSize).isEqualTo(300)
    }

    @Test
    fun `unlinked products are returned when product is deleted and requested link state is unlinked`() {
        val (shopifyProductToDelete, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        // unlisted products are set to deleted and all their options
        // are set to unmatched
        shopifyWebhookService.withWebhooks {
            shopifyClient.unlistProduct(shopifyProductToDelete.id!!)
        }

        val product = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = true,
            includeLinkState = IncludeLinkState.UNLINKED,
        ).posProducts.single()

        assertThat(product.externalId).isEqualTo(shopifyProductToDelete.id.toString())
    }

    @Test
    fun `no products are returned when product is deleted and link state is linked`() {
        val (shopifyProductToDelete, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        shopifyWebhookService.withWebhooks {
            shopifyClient.unlistProduct(shopifyProductToDelete.id!!)
        }

        val response = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = true,
            includeLinkState = IncludeLinkState.LINKED,
        ).posProducts

        // only product is deleted
        assertThat(response).isEmpty()
    }

    @Test
    fun `any link state returns both linked and unlinked products`() {
        val (shopifyProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        val (shopifyProductToDelete, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        shopifyWebhookService.withWebhooks {
            shopifyClient.unlistProduct(shopifyProductToDelete.id!!)
        }

        val anyLinkStateDeletedProduct = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = true,
            includeLinkState = IncludeLinkState.ANY,
        ).posProducts.single()

        assertThat(anyLinkStateDeletedProduct.externalId).isEqualTo(shopifyProductToDelete.id.toString())

        val anyLinkStateNotDeletedProduct = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = false,
            includeLinkState = IncludeLinkState.ANY,
        ).posProducts.single()

        assertThat(anyLinkStateNotDeletedProduct.externalId).isEqualTo(shopifyProduct.id.toString())
    }

    @Test
    fun `product is returned when requested link state is linked and a product variant is deleted`() {
        val (shopifyProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        val variantIdToDelete = shopifyProduct.variants.first().id!!
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.deleteProductVariants(shopifyProduct, setOf(variantIdToDelete))
        }

        val product = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = false,
            includeLinkState = IncludeLinkState.LINKED,
        ).posProducts.single()

        assertThat(product.externalId).isEqualTo(shopifyProduct.id.toString())
    }

    @Test
    fun `product is not returned when requested link state is unlinked and a product variant is deleted`() {
        val (shopifyProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        val variantIdToDelete = shopifyProduct.variants.first().id!!
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.deleteProductVariants(shopifyProduct, setOf(variantIdToDelete))
        }

        val posProducts = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = false,
            includeLinkState = IncludeLinkState.UNLINKED,
        ).posProducts

        assertThat(posProducts).isEmpty()
    }

    @Test
    fun `only linked products are returned when link state is linked and only include deleted is false`() {
        val (shopifyProductToDelete, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        val (shopifyProductNotDeleted, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        shopifyWebhookService.withWebhooks {
            shopifyClient.unlistProduct(shopifyProductToDelete.id!!)
        }

        val response = getPosProducts(
            brandToken = brandToken,
            onlyIncludeDeleted = false,
            includeLinkState = IncludeLinkState.LINKED,
        ).posProducts.single()

        assertThat(response.externalId).isEqualTo(shopifyProductNotDeleted.id.toString())

        val productOption = response.options.single()
        assertThat(productOption.externalId).isEqualTo(shopifyProductNotDeleted.variants.single().id.toString())
        assertThat(productOption.match!!.matchStatus).isEqualTo(MATCHED)
    }

    private fun getPosProducts(
        brandToken: Token<BRAND>,
        query: String? = null,
        page: Int? = 1,
        pageSize: Int? = 2,
        onlyIncludeDeleted: Boolean? = false,
        includeLinkState: IncludeLinkState? = null,
    ): GetPosProductsResponse {
        return adminGetBrandPosProductsAction.getPosProducts(
            brandToken = brandToken,
            query = query,
            page = page,
            pageSize = pageSize,
            onlyIncludeDeleted = onlyIncludeDeleted,
            includeLinkState = includeLinkState,
        )
    }
}

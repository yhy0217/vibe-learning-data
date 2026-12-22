package com.faire.catalogs.brand.services

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.service.RecentlyOosProductsService
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.proto.GetRecentlyOosProductOptionsResponse
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.getOption
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.shop_integration.client.FakeRetailersPosInternalClient
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object RecentlyOosProductsServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RecentlyOosProductsServiceTest {
    @MiskTestModule
    private val module = RecentlyOosProductsServiceTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailersPosInternalClient: FakeRetailersPosInternalClient

    @Inject
    private lateinit var recentlyOosProductsService: RecentlyOosProductsService

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `returns null and zero count when brand has no OOS products`() {
        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertResponseBannerIsEmpty(response)
    }

    @Test
    @RunJobs
    fun `returns null and zero count when no products went OOS`() {
        createProduct("Product 1")

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertResponseBannerIsEmpty(response)
    }

    @Test
    @RunJobs
    fun `does not count products that went OOS more than 14 days ago`() {
        val recentProduct = createProduct("Recent OOS")
        val oldProduct = createProduct("Old OOS")

        val recentOptionToken = recentProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val oldOptionToken = oldProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make recentProduct go OOS 5 days ago
        clock.setNow(now.minusDays(5))
        pauseSalesForOption(recentOptionToken)

        // Make oldProduct go OOS 15 days ago
        clock.setNow(now.minusDays(15))
        pauseSalesForOption(oldOptionToken)

        // Reset clock to now
        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(recentProduct.token)
    }

    @Test
    @RunJobs
    fun `does not return products from other brands`() {
        val brand2 = brandBuilderProvider.get().setName("Brand2").build()

        val brand1Product = createProduct("Brand 1 Product")
        val brand2Product = createProductForBrand(brand2, "Brand 2 Product")

        val brand1OptionToken = brand1Product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val brand2OptionToken = brand2Product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make both products go OOS 5 days ago
        clock.setNow(now.minusDays(5))
        pauseSalesForOption(brand1OptionToken)
        pauseSalesForOption(brand2OptionToken)

        // Reset clock to now
        clock.setNow(now)

        // Brand1 should only see their own products
        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(brand1Product.token)
    }

    @Test
    @RunJobs
    fun `counts multiple options from same product separately`() {
        val product = productBuilderProvider.get()
            .setName("Multi-Option Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)

        val redOptionToken = product.getOption("Red").token!!.toToken<PRODUCT_OPTION>()
        val blueOptionToken = product.getOption("Blue").token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make red option go OOS 5 days ago
        clock.setNow(now.minusDays(5))
        pauseSalesForOption(redOptionToken)

        // Make blue option go OOS 3 days ago (most recent)
        clock.setNow(now.minusDays(3))
        pauseSalesForOption(blueOptionToken)

        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(2)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        assertThat(response.mostRecentOosProductOption!!.productOptionToken).isEqualTo(blueOptionToken.id)
        assertThat(response.mostRecentOosProductOption!!.productOptionName).isEqualTo("Blue")
    }

    @Test
    @RunJobs
    fun `does not count published options of unpublished products`() {
        val publishedProduct = createProduct("Published Product")
        val unpublishedProduct = productBuilderProvider.get()
            .setName("Unpublished Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "Single")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "3-pack")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)

        val publishedOptionToken = publishedProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val unpublishedOptionTokens = unpublishedProduct.options.map { it.token!!.toToken<PRODUCT_OPTION>() }

        val now = clock.currentDateTime()

        clock.setNow(now.minusDays(5))
        pauseSalesForOption(publishedOptionToken)

        clock.setNow(now.minusDays(3))
        for (optionToken in unpublishedOptionTokens) {
            pauseSalesForOption(optionToken)
        }
        unpublishProductKeepingOptionsPublished(unpublishedProduct)

        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(publishedProduct.token)
    }

    @Test
    @RunJobs
    fun `includes products at exactly 14 day boundary`() {
        val product = createProduct("Boundary Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make product go OOS exactly 14 days ago
        clock.setNow(now.minusDays(14))
        pauseSalesForOption(optionToken)

        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(product.token)
    }

    @Test
    @RunJobs
    fun `includes products from 14 days ago regardless of time of day`() {
        val product = createProduct("Time of Day Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Set current time to 3:30 PM on Jan 10
        val now = clock.currentDateTime().withTime(15, 30, 0, 0)
        clock.setNow(now)

        // Make product go OOS at 8:00 AM on Dec 27 (14 days ago)
        // This is 14 days + 7.5 hours ago (more than 336 hours)
        val fourteenDaysAgoMorning = now.minusDays(14).withTime(8, 0, 0, 0)
        clock.setNow(fourteenDaysAgoMorning)
        pauseSalesForOption(optionToken)

        // Reset to current time (3:30 PM)
        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should include product even though it went OOS 14 days + 7.5 hours ago
        // because withTimeAtStartOfDay() includes the entire 14th day
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(product.token)
    }

    @Test
    @RunJobs
    fun `product that went OOS and came back in stock is not counted`() {
        val product = createProduct("Back in Stock Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make product go OOS 5 days ago
        clock.setNow(now.minusDays(5))
        pauseSalesForOption(optionToken)

        // Bring it back in stock 2 days ago
        clock.setNow(now.minusDays(2))
        resumeSalesForOption(optionToken)

        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should NOT be counted since it's no longer SALES_PAUSED
        // (we only count products that are currently OOS)
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(0)
        assertThat(response.mostRecentOosProductOption).isNull()
    }

    @Test
    @RunJobs
    fun `returns most recent OOS timestamp when product went OOS multiple times`() {
        val product = createProduct("Multiple OOS Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // First OOS event - 10 days ago
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(optionToken)

        // Back in stock - 7 days ago
        clock.setNow(now.minusDays(7))
        resumeSalesForOption(optionToken)

        // OOS again (most recent) - 3 days ago
        clock.setNow(now.minusDays(3))
        pauseSalesForOption(optionToken)

        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should be counted since currently SALES_PAUSED
        // and should show the most recent OOS timestamp (3 days ago)
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        with(response.mostRecentOosProductOption!!) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(lastBecameUnpurchasableAt).isEqualTo(now.minusDays(3).millis)
        }
    }

    @Test
    @RunJobs
    fun `returns empty response when inventory sync is enabled`() {
        // Enable inventory sync for this brand
        retailersPosInternalClient.setupMockBrandInventorySyncEnabled(brand.token, true)

        // Create products and make them OOS
        val product1 = createProduct("Product 1")
        val product2 = createProduct("Product 2")

        val product1OptionToken = product1.options.single().token!!.toToken<PRODUCT_OPTION>()
        val product2OptionToken = product2.options.single().token!!.toToken<PRODUCT_OPTION>()

        pauseSalesForOption(product1OptionToken)
        pauseSalesForOption(product2OptionToken)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should return empty response because inventory sync is enabled
        assertResponseBannerIsEmpty(response)
    }

    @Test
    @RunJobs
    fun `counts immediate options and preorder options with zero available inventory`() {
        // Create a product with 2 options: 1 immediate (Red) and 1 preorder (Blue)
        val mixedProduct = productBuilderProvider.get()
            .setName("Mixed Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            )
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(clock.currentDateTime().plusDays(1).millis)
            }
            .build(brand)

        val redOptionToken = mixedProduct.getOption("Red").token!!.toToken<PRODUCT_OPTION>()
        val blueOptionToken = mixedProduct.getOption("Blue").token!!.toToken<PRODUCT_OPTION>()

        // Set the preorder option to have zero available inventory
        setOnHandInventory(blueOptionToken, InventoryQuantity.Quantity.Zero)

        // Make both options go OOS
        pauseSalesForOption(redOptionToken)
        pauseSalesForOption(blueOptionToken)

        assertThat(mixedProduct.getOption("Blue").orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should count both: the immediate Red option AND the preorder Blue option (with zero available)
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(2)
    }

    @Test
    @RunJobs
    fun `excludes preorder options with positive available inventory`() {
        // Create a product with 2 options: 1 immediate (Red) and 1 preorder (Blue)
        val mixedProduct = productBuilderProvider.get()
            .setName("Mixed Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            )
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(clock.currentDateTime().plusDays(1).millis)
            }
            .build(brand)

        val redOptionToken = mixedProduct.getOption("Red").token!!.toToken<PRODUCT_OPTION>()
        val blueOptionToken = mixedProduct.getOption("Blue").token!!.toToken<PRODUCT_OPTION>()

        // Set the preorder option to have positive available inventory
        setOnHandInventory(blueOptionToken, InventoryQuantity.Quantity(10))

        // Make both options go OOS
        pauseSalesForOption(redOptionToken)
        pauseSalesForOption(blueOptionToken)

        assertThat(mixedProduct.getOption("Blue").orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should only count the immediate Red option, not the preorder Blue option (with positive available)
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption!!.productOptionToken).isEqualTo(redOptionToken.id)
    }

    @Test
    @RunJobs
    fun `excludes preorder options with untracked inventory`() {
        val mixedProduct = productBuilderProvider.get()
            .setName("Mixed Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            )
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(clock.currentDateTime().plusDays(1).millis)
            }
            .build(brand)

        val redOptionToken = mixedProduct.getOption("Red").token!!.toToken<PRODUCT_OPTION>()
        val blueOptionToken = mixedProduct.getOption("Blue").token!!.toToken<PRODUCT_OPTION>()

        // Set the preorder option to have untracked inventory (null)
        setOnHandInventory(blueOptionToken, InventoryQuantity.Untracked)

        pauseSalesForOption(redOptionToken)
        pauseSalesForOption(blueOptionToken)

        assertThat(mixedProduct.getOption("Blue").orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should only count the immediate Red option, not the preorder Blue option (with untracked inventory)
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(1)
        assertThat(response.mostRecentOosProductOption!!.productOptionToken).isEqualTo(redOptionToken.id)
    }

    @Test
    @RunJobs
    fun `returns empty response when brand is inactive even with OOS products`() {
        // Create an inactive brand
        val inactiveBrand = brandBuilderProvider.get()
            .setActive(false)
            .build()

        // Create OOS products for the inactive brand
        val product = createProductForBrand(inactiveBrand, "Inactive Brand Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        pauseSalesForOption(optionToken)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(inactiveBrand.token)

        // Should return empty response because brand is inactive
        assertResponseBannerIsEmpty(response)
    }

    @Test
    @RunJobs
    fun `returns empty response when brand has only OOS products older than 14 days`() {
        val oldProduct = createProduct("Old OOS Product 1")

        val oldOptionToken = oldProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make the product go OOS more than 14 days ago
        clock.setNow(now.minusDays(15))
        pauseSalesForOption(oldOptionToken)

        // Reset clock to now
        clock.setNow(now)

        val response = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Should return empty response - no OOS products in last 14 days means no assignment
        assertResponseBannerIsEmpty(response)
    }

    @Test
    @RunJobs
    fun `calling service multiple times returns consistent results`() {
        val product = createProduct("OOS Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        pauseSalesForOption(optionToken)

        val response1 = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)
        val response2 = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)

        // Results should be consistent across calls since the query is read-only
        assertThat(response1.recentlyOosProductOptionsCount).isEqualTo(response2.recentlyOosProductOptionsCount)
        assertThat(response1.mostRecentOosProductOption?.productToken)
            .isEqualTo(response2.mostRecentOosProductOption?.productToken)
    }

    @Test
    @RunJobs
    fun `returns empty response when inventory sync is enabled after having OOS products`() {
        val product = createProduct("OOS Product")
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        pauseSalesForOption(optionToken)

        // First call works (no inventory sync)
        val response1 = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)
        assertThat(response1.mostRecentOosProductOption).isNotNull()

        // Enable inventory sync
        retailersPosInternalClient.setupMockBrandInventorySyncEnabled(brand.token, true)

        // Second call should return empty (inventory sync check runs every time)
        val response2 = recentlyOosProductsService.getRecentlyOosProductOptions(brand.token)
        assertResponseBannerIsEmpty(response2)
    }

    private fun createProduct(name: String): Product {
        return createProductForBrand(brand, name)
    }

    private fun createProductForBrand(brandEvent: BrandEvent, name: String): Product {
        return productBuilderProvider.get()
            .setName(name)
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .build(brandEvent)
    }

    private fun pauseSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setSalesPaused(clock, backorderedDate = null)
            dbOption.setAvailability(false)
        }
    }

    private fun unpublishProductKeepingOptionsPublished(product: Product) {
        val productToken = product.token!!.toToken<PRODUCT>()
        productLifecycleStateManager.unpublish(productToken)
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for (dbOption in dbProduct.getNonDeletedOptions()) {
                dbOption.states.lifecycleState = Product.LifecycleState.PUBLISHED
                dbOption.states.state = Product.State.SALES_PAUSED
                session.update(dbOption)
            }
        }
    }

    private fun resumeSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setForSale()
            dbOption.setAvailability(true)
        }
    }

    private fun setOnHandInventory(optionToken: Token<PRODUCT_OPTION>, quantity: InventoryQuantity) {
        orderInventoryTestUtils.resetOnHandUnits(optionToken, quantity)
    }

    private fun assertResponseBannerIsEmpty(response: GetRecentlyOosProductOptionsResponse) {
        assertThat(response.mostRecentOosProductOption).isNull()
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(0)
    }
}

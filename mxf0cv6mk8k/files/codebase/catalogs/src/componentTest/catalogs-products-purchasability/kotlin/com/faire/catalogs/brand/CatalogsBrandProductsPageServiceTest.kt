package com.faire.catalogs.brand

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.service.CatalogsBrandProductsPageService
import com.faire.catalogs.inventory.CatalogEventSubscriptionTestScenario
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object CatalogsBrandProductsPageServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogsBrandProductsPageServiceTest {

    @MiskTestModule
    private val module = CatalogsBrandProductsPageServiceTestModule

    @Inject
    private lateinit var testScenarioFactory: CatalogEventSubscriptionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    @Inject
    private lateinit var catalogsBrandProductsPageService: CatalogsBrandProductsPageService

    private lateinit var scenario: CatalogEventSubscriptionTestScenario

    @BeforeEach
    fun setup() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
    }

    @Test
    @RunJobs
    fun `getBackInStockSubscribedUsersCountForBrand() only returns count from the specified brand token`() {
        // subscriptions from random, non-overlapping users
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1SmallOptionToken,
            n = 1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1MediumOptionToken,
            n = 1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product2SmallOptionToken,
            n = 1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.bookProductData.product1OptionToken,
            n = 1,
        )

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            scenario.shirtProductData.brand.token,
        )

        assertThat(userCount).isEqualTo(3)
    }

    @Test
    @RunJobs
    fun `Different users subscribing to same product but different options are counted`() {
        val user1 = Token.generate<USER>()
        val user2 = Token.generate<USER>()

        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1SmallOptionToken,
            n = 1,
            userToken = user1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1XLargeOptionToken,
            n = 1,
            userToken = user1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1MediumOptionToken,
            n = 1,
            userToken = user2,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1XLargeOptionToken,
            n = 1,
            userToken = user2,
        )

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            scenario.shirtProductData.brand.token,
        )

        assertThat(userCount).isEqualTo(2)
    }

    @Test
    @RunJobs
    fun `Same user subscribing to different options of the same brand is not double counted`() {
        val user1 = Token.generate<USER>()

        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1SmallOptionToken,
            n = 1,
            userToken = user1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product2MediumOptionToken,
            n = 1,
            userToken = user1,
        )

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            scenario.shirtProductData.brand.token,
        )

        assertThat(userCount).isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `Does not count subscribing to in-stock products`() {
        val user1 = Token.generate<USER>()

        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1LargeOptionToken,
            n = 1,
            userToken = user1,
        )

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            scenario.shirtProductData.brand.token,
        )

        assertThat(userCount).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `Returns zero when brand has no out-of-stock products with subscriptions - early exit optimization`() {
        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            scenario.shirtProductData.brand.token,
        )

        assertThat(userCount).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `Only counts subscriptions for published products - ignores unpublished products`() {
        val customBrand = brandBuilderProvider.get().build()
        val unpublishedOutOfStockProduct = createUnpublishedOutOfStockProduct(customBrand)
        val unpublishedOutOfStockOptionToken =
            unpublishedOutOfStockProduct.options.first().token!!.toToken<PRODUCT_OPTION>()
        val user1 = Token.generate<USER>()

        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = unpublishedOutOfStockOptionToken,
            n = 1,
            userToken = user1,
        )

        var userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            customBrand.token,
        )
        assertThat(userCount).isEqualTo(0)

        productLifecycleStateManager.publish(unpublishedOutOfStockProduct.token!!.toToken())

        userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            customBrand.token,
        )
        assertThat(userCount).isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `Only counts OUT_OF_STOCK products - ignores IN_STOCK products with subscriptions`() {
        val customBrand = brandBuilderProvider.get().build()
        val inStockSalesPausedOptionToken =
            createInStockSalesPausedProduct(customBrand).options.first().token!!.toToken<PRODUCT_OPTION>()
        val outOfStockSalesPausedOptionToken =
            createOutOfStockSalesPausedProduct(customBrand).options.first().token!!.toToken<PRODUCT_OPTION>()
        val user1 = Token.generate<USER>()

        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = inStockSalesPausedOptionToken,
            n = 1,
            userToken = user1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = outOfStockSalesPausedOptionToken,
            n = 1,
            userToken = user1,
        )

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            customBrand.token,
        )

        // Only the OUT_OF_STOCK product should be counted
        assertThat(userCount).isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `Only counts SALES_PAUSED products - ignores other product states with subscriptions`() {
        val customBrand = brandBuilderProvider.get().build()
        val outOfStockForSaleOptionToken =
            createOutOfStockForSaleProduct(customBrand).options.first().token!!.toToken<PRODUCT_OPTION>()
        val outOfStockSalesPausedOptionToken =
            createOutOfStockSalesPausedProduct(customBrand).options.first().token!!.toToken<PRODUCT_OPTION>()
        val user1 = Token.generate<USER>()

        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = outOfStockForSaleOptionToken,
            n = 1,
            userToken = user1,
        )
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = outOfStockSalesPausedOptionToken,
            n = 1,
            userToken = user1,
        )

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            customBrand.token,
        )

        // Only the SALES_PAUSED product should be counted
        assertThat(userCount).isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `Returns zero when products have no subscription metrics`() {
        val customBrand = brandBuilderProvider.get().build()

        val userCount = catalogsBrandProductsPageService.getBackInStockSubscribedUsersCountForBrand(
            customBrand.token,
        )

        assertThat(userCount).isEqualTo(0)
    }

    private fun createUnpublishedOutOfStockProduct(brand: BrandEvent): Product {
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .addProductOption(
                listOf(ProductVariation("size", "small")),
                "unpublishedSmallSku",
            ) {
                availableUnits = -1
            }
            .build(brand)
    }

    private fun createInStockSalesPausedProduct(brand: BrandEvent): Product {
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addProductOption(
                listOf(ProductVariation("size", "small")),
                "inStockSalesPausedSku",
            ) {
                availableUnits = 10
                state(Product.State.SALES_PAUSED)
            }
            .build(brand)
    }

    private fun createOutOfStockSalesPausedProduct(brand: BrandEvent): Product {
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addProductOption(
                listOf(ProductVariation("size", "medium")),
                "outOfStockSalesPausedSku",
            ) {
                availableUnits = 0
                state(Product.State.SALES_PAUSED)
            }
            .build(brand)
    }

    private fun createOutOfStockForSaleProduct(brand: BrandEvent): Product {
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addProductOption(
                listOf(ProductVariation("size", "large")),
                "outOfStockForSaleSku",
            ) {
                availableUnits = 0
                state(Product.State.FOR_SALE)
            }
            .build(brand)
    }
}

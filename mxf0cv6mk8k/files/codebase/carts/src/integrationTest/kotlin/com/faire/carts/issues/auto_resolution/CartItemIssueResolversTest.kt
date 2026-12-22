package com.faire.carts.issues.auto_resolution

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItemIssues
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemIssueResolversTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setTesterPrice(moneyOf(5_00, USD))
            .build(brand)
        productOption = product.options.single()

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 6L,
                    includesTester = true,
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `remove resolver sets quantity to zero and persists change`() {
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(state = Product.State.NOT_FOR_SALE, lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }

        taskRunner.runTask<AutoResolutionTask>()
        with(retailerUser.getCart(brandTokens = listOf(brand.token))) {
            assertThat(getAllCartItemIssues()).isEmpty()
            assertThat(getAllCartItems()).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `change quantity resolver changes quantity to issue suggested quantity`() {
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(minOrderQuantity = 12)
        }

        taskRunner.runTask<AutoResolutionTask>()
        with(retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()) {
            assertThat(quantity).isEqualTo(12)
            assertThat(issues).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `remove tester resolver removes tester from the cart item`() {
        testSetupHelper.updateProduct(product.token) { event -> event.copy(testerPrices = listOf()) }
        testSetupHelper.updateProductOption(productOption.token) { event -> event.copy(hasTesters = false) }

        taskRunner.runTask<AutoResolutionTask>()
        with(retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()) {
            assertThat(includesTester).isFalse()
            assertThat(issues).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `price update resolver updates prices`() {
        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(10_00L, USD),
                        retailPrice = moneyOf(20_00L, USD),
                    ),
                ),
            )
        }

        taskRunner.runTask<AutoResolutionTask>()
        with(retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()) {
            assertThat(price).isEqualToUSD(10_00L)
            assertThat(retailPrice).isEqualToUSD(20_00L)
            assertThat(issues).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `price update resolver updates prices - non USD`() {
        conversionRateRetriever.configureRate(GBP, USD, 0.7)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(10_00L, GBP),
                        retailPrice = moneyOf(20_00L, GBP),
                    ),
                ),
            )
        }

        taskRunner.runTask<AutoResolutionTask>()
        with(retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()) {
            assertThat(price).isEqualToUSD(7_00L) // 10 GBP to USD
            assertThat(retailPrice).isEqualToUSD(14_00L) // 20 GBP to USD
            assertThat(issues).isEmpty()
        }
    }
}

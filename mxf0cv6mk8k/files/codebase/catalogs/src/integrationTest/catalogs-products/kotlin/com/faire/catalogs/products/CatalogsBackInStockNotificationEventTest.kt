package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventory
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBackInStockNotificationEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @RunJobs
    @Test
    fun `removing product backordered until date emits notification`() {
        val product = productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).millis)
            .build(brand)

        eventBus.clearEvents<BackInStockNotificationEvent>()

        brandUser.updateProduct(
            product.copy(
                backorderedUntilDate = null,
                options = product.options.map { it.copy(backorderedUntilDate = null) },
            ),
        )

        assertBackInStockNotificationEvents(
            Expected(product),
            Expected(product, product.options.single()),
        )
    }

    @RunJobs
    @Test
    fun `removing product option backordered until date emits notification`() {
        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation(name = "var", value_ = "A")),
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        state = Product.State.SALES_PAUSED,
                        backorderedUntilDate = clock.currentDateTime().plusDays(7).millis,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "var", value_ = "B")),
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                    ),
                ),
            )
            .build(brand)

        eventBus.clearEvents<BackInStockNotificationEvent>()

        brandUser.updateProduct(
            product.copy(
                options = product.options.map { it.copy(backorderedUntilDate = null) },
            ),
        )

        assertBackInStockNotificationEvents(
            Expected(product, product.getOption("A")),
        )
    }

    @RunJobs
    @Test
    fun `updating product option to be published emits notification`() {
        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation(name = "var", value_ = "A")),
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                        state = Product.State.NOT_FOR_SALE,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "var", value_ = "B")),
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        state = Product.State.FOR_SALE,
                    ),
                ),
            )
            .build(brand)

        eventBus.clearEvents<BackInStockNotificationEvent>()

        brandUser.updateProduct(
            product.copy(
                options = product.options.map { option ->
                    option.copy(
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        state = Product.State.FOR_SALE,
                    )
                },
            ),
        )

        // ProductManager calls productSaleStateManager.maybeSetPublishedOptionForSale twice,
        // once due to lifecycle update and once because for-sale product is being updated;
        // each call publishes the back-in-stock event for the option :(
        assertBackInStockNotificationEvents(
            Expected(product, product.getOption("A")),
            Expected(product, product.getOption("A")),
        )
    }

    @RunJobs
    @Test
    fun `updating product option to have inventory emits notification`() {
        val product = productBuilderProvider.get()
            .setAvailableUnits(-100L)
            .build(brand)

        eventBus.clearEvents<BackInStockNotificationEvent>()

        brandUser.updateOnHandInventory(product, 100L)

        assertBackInStockNotificationEvents(
            Expected(product),
            Expected(product, product.options.single()),
        )
    }

    @RunJobs
    @Test
    fun `updating stock for unpublished product does not emit notification`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .setAvailableUnits(-100L)
            .build(brand)

        eventBus.clearEvents<BackInStockNotificationEvent>()

        brandUser.updateOnHandInventory(product, 100L)

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
    }

    @RunJobs
    @Test
    fun `updating published product does not emit notification`() {
        val product = productBuilderProvider.get()
            .setAvailableUnits(100L)
            .build(brand)

        eventBus.clearEvents<BackInStockNotificationEvent>()

        brandUser.updateOnHandInventory(product, 99L)

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
    }

    private fun assertBackInStockNotificationEvents(vararg expected: Expected) {
        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>())
            .containsExactlyInAnyOrderElementsOf(
                expected.map { expectedTokens ->
                    BackInStockNotificationEvent(
                        productToken = expectedTokens.product.token!!.toToken(),
                        productOptionToken = expectedTokens.productOption?.token?.toToken(),
                        brandToken = brand.token,
                    )
                },
            )
    }

    private data class Expected(val product: Product, val productOption: ProductOption? = null)
}

private fun Product.getOption(variation: String): ProductOption =
    options.single { it.variations.single().value_ == variation }

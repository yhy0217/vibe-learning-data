package com.faire.catalogs.products.actions.shop_integration

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest.OptionInventory
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.CatalogsInventoryRPCServiceClientTestModule
import com.faire.catalogs.test.inventory.internalResetAvailableInventoryLevels
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.getOptionByName
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@MiskTest(startService = true)
internal class ShopIntegrationProductsActionsTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
        CatalogsInventoryRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var catalogsInventoryRPCServiceClient: CatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var testScenarioFactory: ShopIntegrationInternalApiTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUser
        brandToken = brand.token
    }

    @Test
    fun `update prices not blocked on preorder validation for unpublished product with sales_paused options`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), PREORDER)
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // advance past the ship date
        clock.advance(31, TimeUnit.DAYS)

        // set all options to SALES_PAUSED by going out-of-stock
        catalogsInventoryRPCServiceClient.internalResetAvailableInventoryLevels(
            brandToken = brandToken,
            inventoryUpdates = product.options.map {
                OptionInventory(it.token!!, availableQuantity = protoQuantity(-1))
            },
        )

        // shouldn't start throwing ship date validation since the Product preorder fields are left unchanged
        val newPriceForOption = constructSingleInternalPrice(
            wholesalePriceCents = 15_00L,
            retailPriceCents = 30_00L,
            currency = "USD",
        )

        val optionPrices = product.options.associate {
            it.token!! to InternalProductOptionPricesUpdate(prices = newPriceForOption)
        }

        catalogsRPCServiceClient.updateProductPrices(product.token!!.toToken(), optionPrices)
    }

    @Test
    fun `inventory updates trigger recompute of product orderability fields for draft products`() {
        val firstShipDate = clock.currentDateTime().plusDays(10).setTimeForPreorderDates()
        val firstShipDays = 10
        val secondShipDate = clock.currentDateTime().plusDays(20).setTimeForPreorderDates()
        val secondShipDays = 20

        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = firstShipDate,
                expectedShipWindowDays = firstShipDays,
            )
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = secondShipDate,
                expectedShipWindowDays = secondShipDays,
            )
            .setLifecycleState(DRAFT)
            .build(brand)

        assertThat(product.expectedShipDate).isEqualTo(firstShipDate.millis)
        assertThat(product.expectedShipWindowDays).isEqualTo(30)

        // set last option to SALES_PAUSED by going out-of-stock
        val smallToken = product.getOptionByName("S").token
        catalogsInventoryRPCServiceClient.internalResetAvailableInventoryLevels(
            brandToken = brandToken,
            inventoryUpdates = product.options
                .filter { it.token != smallToken }
                .map { option ->
                    OptionInventory(option.token!!, protoQuantity(-1))
                },
        )

        val productOptionSalesPaused = brandUser.getProduct(product.token!!.toToken())
        with(productOptionSalesPaused.getOptionByName("S")) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
        }

        with(productOptionSalesPaused.getOptionByName("M")) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
        }

        // orderability fields are not updated because the product is draft
        assertThat(productOptionSalesPaused.expectedShipDate).isEqualTo(firstShipDate.millis)
        assertThat(productOptionSalesPaused.expectedShipWindowDays).isEqualTo(10) // second option is paused.
    }

    @Test
    fun `inventory updates trigger recompute of product orderability fields for published products`() {
        val firstShipDate = clock.currentDateTime().plusDays(10).setTimeForPreorderDates()
        val firstShipDays = 10
        val secondShipDate = clock.currentDateTime().plusDays(20).setTimeForPreorderDates()
        val secondShipDays = 20

        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = firstShipDate,
                expectedShipWindowDays = firstShipDays,
            )
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = secondShipDate,
                expectedShipWindowDays = secondShipDays,
            )
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThat(product.expectedShipDate).isEqualTo(firstShipDate.millis)
        assertThat(product.expectedShipWindowDays).isEqualTo(30)

        // set last option to SALES_PAUSED by going out-of-stock
        val smallToken = product.getOptionByName("S").token
        catalogsInventoryRPCServiceClient.internalResetAvailableInventoryLevels(
            brandToken = brandToken,
            inventoryUpdates = product.options
                .filter { it.token != smallToken }
                .map { option ->
                    OptionInventory(option.token!!, protoQuantity(-1))
                },
        )

        val productOptionSalesPaused = brandUser.getProduct(product.token!!.toToken())
        with(productOptionSalesPaused.getOptionByName("S")) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
        }

        with(productOptionSalesPaused.getOptionByName("M")) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
        }

        assertThat(productOptionSalesPaused.expectedShipDate).isEqualTo(firstShipDate.millis)
        assertThat(productOptionSalesPaused.expectedShipWindowDays).isEqualTo(10) // second option is paused
    }

    private fun constructSingleInternalPrice(
        wholesalePriceCents: Long,
        retailPriceCents: Long,
        currency: String,
    ): List<InternalProductOption.Price> {
        return listOf(
            InternalProductOption.Price(
                wholesalePrice = moneyOf(wholesalePriceCents, currencyCode = currency),
                retailPrice = moneyOf(retailPriceCents, currencyCode = currency),
            ),
        )
    }
}

private fun protoQuantity(value: Long?): InventoryQuantity {
    return com.faire.products.inventory.InventoryQuantity.fromNullableLong(value).toProto()
}

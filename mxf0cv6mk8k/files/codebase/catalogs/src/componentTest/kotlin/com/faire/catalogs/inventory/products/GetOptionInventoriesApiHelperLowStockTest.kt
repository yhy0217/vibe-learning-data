package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.createAdminDelistedProduct
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_FALSE
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_TRUE
import com.faire.proto.product.ProductInventoryStatus
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class GetOptionInventoriesApiHelperLowStockTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = fixture.seedBrandAndSignIn()
    }

    @Test
    fun `low stock filter returns only options with LOW_STOCK signal`() {
        val product = fixture.buildProductWithOptions(
            brand = brand,
            name = "low stock filter product",
            optionCodes = listOf("LOW-STOCK", "IN-STOCK", "OUT-OF-STOCK"),
        )
        fixture.upsertInventorySignal(
            product.options.single { it.brandCode == "LOW-STOCK" }.token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )
        fixture.upsertInventorySignal(
            product.options.single { it.brandCode == "IN-STOCK" }.token!!,
            ProductOptionInventoryStatus.IN_STOCK,
        )
        fixture.upsertInventorySignal(
            product.options.single { it.brandCode == "OUT-OF-STOCK" }.token!!,
            ProductOptionInventoryStatus.OUT_OF_STOCK,
        )

        with(fixture.getOptionInventories(lowStockInventoryRequest())) {
            assertThat(options.map { it.brandCode }).containsExactly("LOW-STOCK")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }
    }

    @Test
    fun `low stock filter pagination works correctly`() {
        val lowStockProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "low stock pagination product",
            optionCodes = (1..5).map { "LOW-$it" },
        )
        val nonLowStockProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "non low stock pagination product",
            optionCodes = (1..3).map { "NOT-LOW-$it" },
        )

        lowStockProduct.options.forEach { option ->
            fixture.upsertInventorySignal(option.token!!, ProductOptionInventoryStatus.LOW_STOCK)
        }
        nonLowStockProduct.options.forEach { option ->
            fixture.upsertInventorySignal(option.token!!, ProductOptionInventoryStatus.IN_STOCK)
        }

        with(fixture.getOptionInventories(lowStockInventoryRequest(pageNumber = 1, pageSize = 2))) {
            assertThat(options).hasSize(2)
            assertThat(options.map { it.brandCode!! }).allMatch { it.startsWith("LOW-") }
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(nextRequest!!.filterBy).isEqualTo(FilterBy.LOW_STOCK)
        }

        with(fixture.getOptionInventories(lowStockInventoryRequest(pageNumber = 3, pageSize = 2))) {
            assertThat(options).hasSize(1)
            assertThat(options.single().brandCode).startsWith("LOW-")
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(nextRequest).isNull()
        }
    }

    @Test
    fun `low stock filter returns empty when signals table empty`() {
        fixture.buildProductWithOptions(
            brand = brand,
            name = "no signals product",
            optionCodes = (1..3).map { "NO-SIGNAL-$it" },
        )

        with(fixture.getOptionInventories(lowStockInventoryRequest())) {
            assertThat(options).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
        }
    }

    @Test
    fun `low stock filter is brand isolated`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherProduct = productBuilderProvider.get()
            .setName("other brand low stock product")
            .build(otherBrand)

        fixture.upsertInventorySignal(otherProduct.getDefaultOption().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        with(fixture.getOptionInventories(lowStockInventoryRequest())) {
            assertThat(options).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
        }
    }

    @Test
    fun `low stock filter respects lifecycle filter`() {
        val draftProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "draft low stock product",
            optionCodes = listOf("DRAFT-LOW-STOCK"),
            lifecycleState = DRAFT,
        )

        fixture.upsertInventorySignal(draftProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        with(fixture.getOptionInventories(lowStockInventoryRequest())) {
            assertThat(options).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
        }
    }

    @Test
    fun `option inventoryStatus reflects the persisted per-option signal`() {
        val product = fixture.buildProductWithOptions(
            brand = brand,
            name = "signal badge product",
            optionCodes = listOf("SIG-LOW", "SIG-IN", "SIG-OUT", "SIG-NONE"),
        )

        fixture.upsertInventorySignal(
            product.options.single { it.brandCode == "SIG-LOW" }.token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )
        fixture.upsertInventorySignal(
            product.options.single { it.brandCode == "SIG-IN" }.token!!,
            ProductOptionInventoryStatus.IN_STOCK,
        )
        fixture.upsertInventorySignal(
            product.options.single { it.brandCode == "SIG-OUT" }.token!!,
            ProductOptionInventoryStatus.OUT_OF_STOCK,
        )

        val statusesByBrandCode = fixture.getOptionInventories().options
            .associate { it.brandCode to it.inventoryStatus }

        assertThat(statusesByBrandCode).isEqualTo(
            mapOf(
                "SIG-LOW" to ProductInventoryStatus.LOW_STOCK,
                "SIG-IN" to ProductInventoryStatus.IN_STOCK,
                "SIG-OUT" to ProductInventoryStatus.OUT_OF_STOCK,
                "SIG-NONE" to null,
            ),
        )
    }

    @Test
    fun `LOW_STOCK badge is suppressed for continue-selling and preorderable products`() {
        val continueSellingProduct = productBuilderProvider.get()
            .setName("continue selling product")
            .setAllowSalesWhenOutOfStock(true)
            .build(brand)
        val preorderProduct = productBuilderProvider.get()
            .setName("preorder product")
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(10L)
            .build(brand)

        fixture.upsertInventorySignal(
            continueSellingProduct.getDefaultOption().token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )
        fixture.upsertInventorySignal(
            preorderProduct.getDefaultOption().token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )

        val statusesByProductName = fixture.getOptionInventories().options
            .associate { it.productName to it.inventoryStatus }

        assertThat(statusesByProductName).isEqualTo(
            mapOf(
                "continue selling product" to null,
                "preorder product" to null,
            ),
        )
    }

    @Test
    fun `low stock filter excludes continue-selling and preorderable products`() {
        val eligibleProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "eligible low stock product",
            optionCodes = listOf("ELIGIBLE-LOW"),
        )
        val continueSellingProduct = productBuilderProvider.get()
            .setName("continue selling low stock product")
            .setAllowSalesWhenOutOfStock(true)
            .build(brand)
        val preorderProduct = productBuilderProvider.get()
            .setName("preorder low stock product")
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(10L)
            .build(brand)

        fixture.upsertInventorySignal(eligibleProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)
        fixture.upsertInventorySignal(
            continueSellingProduct.getDefaultOption().token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )
        fixture.upsertInventorySignal(preorderProduct.getDefaultOption().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        with(fixture.getOptionInventories(lowStockInventoryRequest())) {
            assertThat(options.map { it.brandCode }).containsExactly("ELIGIBLE-LOW")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }
    }

    @Test
    fun `totalResultsByState includes a LOW_STOCK bucket regardless of active tab`() {
        val lowStockProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "low stock count product",
            optionCodes = listOf("LOW-COUNT-1", "LOW-COUNT-2"),
        )
        val inStockProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "plain count product",
            optionCodes = listOf("IN-COUNT-1"),
        )
        lowStockProduct.options.forEach { option ->
            fixture.upsertInventorySignal(option.token!!, ProductOptionInventoryStatus.LOW_STOCK)
        }
        inStockProduct.options.forEach { option ->
            fixture.upsertInventorySignal(option.token!!, ProductOptionInventoryStatus.IN_STOCK)
        }

        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get()
            .setName("other brand low stock product")
            .build(otherBrand)
        fixture.upsertInventorySignal(otherBrandProduct.getDefaultOption().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        with(fixture.getOptionInventories()) {
            assertThat(totalResultsByState[FilterBy.LOW_STOCK.toString()]).isEqualTo(2)
            assertThat(totalResults).isEqualTo(3)
        }

        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(totalResultsByState[FilterBy.LOW_STOCK.toString()]).isEqualTo(2)
        }

        with(fixture.getOptionInventories(query = "plain count")) {
            assertThat(totalResultsByState[FilterBy.LOW_STOCK.toString()]).isEqualTo(0)
        }
    }

    @Test
    fun `LOW_STOCK bucket does not count options under draft products`() {
        val draftProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "draft low stock count product",
            optionCodes = listOf("DRAFT-LOW-COUNT"),
            lifecycleState = DRAFT,
        )
        fixture.upsertInventorySignal(draftProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        assertThat(fixture.getOptionInventories().totalResultsByState[FilterBy.LOW_STOCK.toString()])
            .isEqualTo(0)
    }

    @Test
    fun `LOW_STOCK bucket applies the same suppression as the low stock tab`() {
        val eligibleProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "eligible bucket product",
            optionCodes = listOf("BUCKET-LOW"),
        )
        val continueSellingProduct = productBuilderProvider.get()
            .setName("continue selling bucket product")
            .setAllowSalesWhenOutOfStock(true)
            .build(brand)
        val preorderProduct = productBuilderProvider.get()
            .setName("preorder bucket product")
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(10L)
            .build(brand)

        fixture.upsertInventorySignal(eligibleProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)
        fixture.upsertInventorySignal(
            continueSellingProduct.getDefaultOption().token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )
        fixture.upsertInventorySignal(preorderProduct.getDefaultOption().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        assertThat(fixture.getOptionInventories().totalResultsByState[FilterBy.LOW_STOCK.toString()])
            .isEqualTo(1)
    }

    @Test
    fun `LOW_STOCK bucket excludes admin-delisted products`() {
        val listedProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "listed low stock count product",
            optionCodes = listOf("LISTED-LOW"),
        )
        val delistedProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "delisted low stock count product",
            optionCodes = listOf("DELISTED-LOW"),
        )
        fixture.upsertInventorySignal(listedProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)
        fixture.upsertInventorySignal(delistedProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        val adminUserToken = Token.generate<USER>()
        serviceEventFixture.createAdminDelistedProduct(
            productToken = delistedProduct.token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserToken,
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Delist for count test",
        )

        assertThat(fixture.getOptionInventories().totalResultsByState[FilterBy.LOW_STOCK.toString()])
            .isEqualTo(1)
        with(fixture.getOptionInventories(lowStockInventoryRequest())) {
            assertThat(options.map { it.brandCode }).containsExactly("LISTED-LOW")
        }
    }

    @Test
    fun `LOW_STOCK badge is suppressed for sales-paused products`() {
        val eligibleProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "eligible badge product",
            optionCodes = listOf("BADGE-ELIGIBLE"),
        )
        val salesPausedProduct = productBuilderProvider.get()
            .setName("sales paused badge product")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(30).millis)
            .build(brand)

        fixture.upsertInventorySignal(eligibleProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)
        fixture.upsertInventorySignal(salesPausedProduct.getDefaultOption().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        val statusesByProductName = fixture.getOptionInventories().options
            .associate { it.productName to it.inventoryStatus }

        assertThat(statusesByProductName["eligible badge product"]).isEqualTo(ProductInventoryStatus.LOW_STOCK)
        assertThat(statusesByProductName["sales paused badge product"]).isNull()
    }

    @Test
    fun `LOW_STOCK filter and count exclude unpublished and sales-paused products`() {
        val eligibleProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "eligible filter product",
            optionCodes = listOf("FILTER-ELIGIBLE"),
        )
        val unpublishedProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "unpublished filter product",
            optionCodes = listOf("FILTER-UNPUBLISHED"),
            lifecycleState = UNPUBLISHED,
        )
        val salesPausedProduct = productBuilderProvider.get()
            .setName("sales paused filter product")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(30).millis)
            .build(brand)

        fixture.upsertInventorySignal(eligibleProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)
        fixture.upsertInventorySignal(unpublishedProduct.options.single().token!!, ProductOptionInventoryStatus.LOW_STOCK)
        fixture.upsertInventorySignal(salesPausedProduct.getDefaultOption().token!!, ProductOptionInventoryStatus.LOW_STOCK)

        assertThat(fixture.getOptionInventories().totalResultsByState[FilterBy.LOW_STOCK.toString()])
            .isEqualTo(1)
        assertThat(fixture.getOptionInventories(lowStockInventoryRequest()).options.map { it.brandCode })
            .containsExactly("FILTER-ELIGIBLE")
    }

    @Test
    fun `the LOW_STOCK badge stays a cross-tab total under every low activity filter`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819, true)
        val lowStockProduct = fixture.buildProductWithOptions(
            brand = brand,
            name = "low stock product",
            optionCodes = listOf("LOW-1"),
        )
        fixture.upsertInventorySignal(
            lowStockProduct.options.single().token!!,
            ProductOptionInventoryStatus.LOW_STOCK,
        )
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        with(fixture.getOptionInventories()) {
            assertThat(totalResultsByState[FilterBy.LOW_STOCK.toString()]).isEqualTo(1)
        }

        with(fixture.getOptionInventories(lowActivityProductsFilter = ONLY_FALSE)) {
            assertThat(totalResultsByState[FilterBy.LOW_STOCK.toString()]).isEqualTo(1)
        }

        with(fixture.getOptionInventories(lowActivityProductsFilter = ONLY_TRUE)) {
            assertThat(totalResultsByState[FilterBy.LOW_STOCK.toString()]).isEqualTo(1)
        }
    }
}

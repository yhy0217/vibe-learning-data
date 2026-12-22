package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819
import com.faire.catalogs.test.inventory.InventoryProductOptionFixtures.inventoryOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.products.createAdminDelistedProduct
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
import com.faire.proto.data.GetOptionInventoriesRequest.State.LOW_ACTIVITY_PRODUCTS
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_FALSE
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_TRUE
import com.faire.proto.data.RequestPaginationData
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
internal class GetOptionInventoriesApiHelperTabCountsTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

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
    fun `brand can filter options by state`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, false)

        productBuilderProvider.get()
            .setName("active_product")
            .build(brand)

        productBuilderProvider.get()
            .setName("mixed_state_product")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = SOFT_DELETED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = UNPUBLISHED,
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("backordered_product")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(10).millis)
            .build(brand)

        val outOfStockProduct = productBuilderProvider.get()
            .setName("out_of_stock_product")
            .setUnitMultiplier(5L)
            .setMinOrderQuantity(10L)
            .build(brand)
        fixture.updateOnHandInventory(outOfStockProduct, 1L)

        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(options).hasSize(3)
            assertThat(options.map { it.productName }).containsExactlyInAnyOrder(
                "active_product",
                "mixed_state_product",
                "mixed_state_product",
            )
            assertThat(options).allMatch { it.brandAvailability == Product.BrandAvailability.IN_STOCK }
        }

        with(fixture.getOptionInventories(state = AVAILABILITY_OUT_OF_STOCK)) {
            assertThat(options).hasSize(2)
            assertThat(options.map { it.productName }).containsExactlyInAnyOrder(
                "backordered_product",
                "out_of_stock_product",
            )
            assertThat(options).allMatch { it.brandAvailability == Product.BrandAvailability.OUT_OF_STOCK }
        }
    }

    @Test
    fun `brand can see total result counts by availability`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, false)

        // 2 in stock, 0 out of stock options
        productBuilderProvider.get()
            .setName("candles")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = UNPUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "4")),
                        lifecycleState = SOFT_DELETED,
                    ),
                ),
            )
            .build(brand)

        // 1 in stock, 1 out of stock options
        productBuilderProvider.get()
            .setName("bag")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        availableUnits = 0L,
                        lifecycleState = UNPUBLISHED,
                    ),
                ),
            )
            .build(brand)

        // 1 out of stock option (backordered)
        productBuilderProvider.get()
            .setName("another bag")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(10).millis)
            .build(brand)

        // Not affected by state filtering
        var response = fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)
        assertThat(response.totalResults).isEqualTo(5L)
        with(response.totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(3)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(2) // 1 backordered, 1 out of stock
        }

        // Correctly filters by search queries
        response = fixture.getOptionInventories(query = "bag")
        assertThat(response.totalResults).isEqualTo(3L)
        with(response.totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(1)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(2) // 1 backordered, 1 out of stock
        }

        response = fixture.getOptionInventories()
        assertThat(response.totalResults).isEqualTo(5L)
        with(response.totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(3)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(2) // 1 backordered, 1 out of stock
        }
    }

    @Test
    fun `preorder out-of-stock options are excluded from out-of-stock tab and appear in preorder tab when setting enabled`() {
        val preorderOosProductName = "preorder out of stock product"
        val nonPreorderOosProductName = "non preorder out of stock product"

        productBuilderProvider.get()
            .setName(preorderOosProductName)
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(0L)
            .build(brand)
        productBuilderProvider.get()
            .setName(nonPreorderOosProductName)
            .setAvailableUnits(0L)
            .build(brand)

        // Setting OFF: OOS preorder appears in both OOS and preorder tabs (backward-compat)
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, false)
        with(fixture.getOptionInventories(state = AVAILABILITY_OUT_OF_STOCK)) {
            assertThat(options).hasSize(2)
            assertThat(options.map { it.productName }).contains(preorderOosProductName)
            assertThat(options.map { it.productName }).contains(nonPreorderOosProductName)
        }
        with(fixture.getOptionInventories(state = ORDERABILITY_PREORDER)) {
            assertThat(options).hasSize(1)
            assertThat(options.single().productName).isEqualTo(preorderOosProductName)
        }

        // Setting ON: OOS preorder moves exclusively to the preorder tab
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, true)
        with(fixture.getOptionInventories(state = AVAILABILITY_OUT_OF_STOCK)) {
            assertThat(options).hasSize(1)
            assertThat(options.single().productName).isEqualTo(nonPreorderOosProductName)
        }
        with(fixture.getOptionInventories(state = ORDERABILITY_PREORDER)) {
            assertThat(options).hasSize(1)
            assertThat(options.single().productName).isEqualTo(preorderOosProductName)
        }
    }

    @Test
    fun `preorder in-stock options remain in in-stock tab when preorder-tab setting is off`() {
        val preorderInStockProductName = "preorder in stock product"
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, false)

        productBuilderProvider.get()
            .setName(preorderInStockProductName)
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(10L)
            .build(brand)

        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(options).hasSize(1)
            assertThat(options.single().productName).isEqualTo(preorderInStockProductName)
        }
        with(fixture.getOptionInventories(state = ORDERABILITY_PREORDER)) {
            assertThat(options).hasSize(1)
            assertThat(options.single().productName).isEqualTo(preorderInStockProductName)
        }
    }

    @Test
    fun `preorder in-stock options are in preorder tab and excluded from in-stock tab when setting enabled`() {
        val preorderInStockProductName = "preorder in stock product"
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, true)

        productBuilderProvider.get()
            .setName(preorderInStockProductName)
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(10L)
            .build(brand)

        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(options).isEmpty()
        }
        with(fixture.getOptionInventories(state = ORDERABILITY_PREORDER)) {
            assertThat(options).hasSize(1)
            assertThat(options.single().productName).isEqualTo(preorderInStockProductName)
        }
    }

    @Test
    fun `unpublished tab returns unpublished options in both stock states`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        fixture.setupPublishedAndUnpublishedOptions(brand)

        with(fixture.getOptionInventories(effectiveLifecycleState = UNPUBLISHED)) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("UNPUB-IN", "UNPUB-OOS")
            assertThat(totalResultsByState[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(2)
        }
    }

    @Test
    fun `AVAILABILITY_UNPUBLISHED state returns unpublished options in both stock states`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        fixture.setupPublishedAndUnpublishedOptions(brand)

        with(fixture.getOptionInventories(state = AVAILABILITY_UNPUBLISHED)) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("UNPUB-IN", "UNPUB-OOS")
            assertThat(options.map { it.effectiveLifecycleState }).containsOnly(UNPUBLISHED)
            assertThat(totalResultsByState[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(2)
        }
    }

    @Test
    fun `AVAILABILITY_UNPUBLISHED state returns published options under unpublished parents`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        fixture.setupPublishedOptionUnderUnpublishedParent(brand)

        productBuilderProvider.get()
            .setName("truly published for sale")
            .setBrandCode("TRUE-PUBLISHED")
            .build(brand)

        with(fixture.getOptionInventories(state = AVAILABILITY_UNPUBLISHED)) {
            assertThat(options.map { it.brandCode }).containsExactly("UNDER-UNPUBLISHED-PARENT")
            assertThat(options.single().lifecycleState).isEqualTo(PUBLISHED)
            assertThat(options.single().effectiveLifecycleState).isEqualTo(UNPUBLISHED)
        }
    }

    @Test
    fun `availability tabs exclude unpublished options when the unpublished tab is enabled`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        fixture.setupPublishedAndUnpublishedOptions(brand)

        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(options.map { it.brandCode }).containsExactly("PUB-IN")
        }
        with(fixture.getOptionInventories(state = AVAILABILITY_OUT_OF_STOCK)) {
            assertThat(options.map { it.brandCode }).containsExactly("PUB-OOS")
        }
    }

    @Test
    fun `all tab total stays the sum of the tab counts when the unpublished tab is enabled`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        fixture.setupPublishedAndUnpublishedOptions(brand)

        val tabCountKeys = listOf(
            AVAILABILITY_IN_STOCK.toString(),
            AVAILABILITY_OUT_OF_STOCK.toString(),
            ORDERABILITY_PREORDER.toString(),
            AVAILABILITY_UNPUBLISHED.toString(),
        )

        with(fixture.getOptionInventories()) {
            assertThat(options.map { it.brandCode })
                .containsExactlyInAnyOrder("PUB-IN", "PUB-OOS", "UNPUB-IN", "UNPUB-OOS")
            assertThat(totalResultsByState[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[ORDERABILITY_PREORDER.toString()]).isEqualTo(0)
            assertThat(totalResultsByState[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(2)
            assertThat(totalResults).isEqualTo(tabCountKeys.sumOf { key -> totalResultsByState[key] ?: 0 })
        }
    }

    @Test
    fun `unpublished options stay on the availability tabs when the unpublished tab is disabled`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, false)
        fixture.setupPublishedAndUnpublishedOptions(brand)

        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("PUB-IN", "UNPUB-IN")
        }
        with(fixture.getOptionInventories(state = AVAILABILITY_OUT_OF_STOCK)) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("PUB-OOS", "UNPUB-OOS")
        }
        with(fixture.getOptionInventories()) {
            assertThat(totalResultsByState[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(2)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(2)
            assertThat(totalResultsByState).doesNotContainKey(AVAILABILITY_UNPUBLISHED.toString())
            assertThat(totalResults).isEqualTo(4)
        }
    }

    @Test
    fun `totalResultsByState reports low activity products outside the all tab total`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819, true)
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        with(fixture.getOptionInventories()) {
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(2)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
            assertThat(totalResults).isEqualTo(2)
        }
    }

    @Test
    fun `a delisted low activity option is in neither the rows nor the low activity count`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819, true)
        fixture.setupDormantAndActiveOutOfStockProducts(brand)
        val delistedDormantProduct = productBuilderProvider.get()
            .setName("delisted dormant out of stock product")
            .setProductOptions(
                listOf(inventoryOption("DELISTED-DORMANT-OOS", PUBLISHED, Product.BrandAvailability.OUT_OF_STOCK)),
            )
            .build(brand)
        fixture.markProductDormantEligible(delistedDormantProduct.token!!.toToken<PRODUCT>())
        val adminUserToken = Token.generate<USER>()
        serviceEventFixture.createAdminDelistedProduct(
            productToken = delistedDormantProduct.token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserToken,
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Delist for low activity count test",
        )

        with(fixture.getOptionInventories()) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("DORMANT-OOS", "ACTIVE-OOS")
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(3)
        }

        with(fixture.getOptionInventories(lowActivityProductsFilter = ONLY_TRUE)) {
            assertThat(options.map { it.brandCode }).containsExactly("DORMANT-OOS")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
        }

        with(fixture.getOptionInventories(lowActivityProductsFilter = ONLY_FALSE)) {
            assertThat(options.map { it.brandCode }).containsExactly("ACTIVE-OOS")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(2)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
        }
    }

    @Test
    fun `nextRequest carries the low activity products filter to the following page`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819, true)
        fixture.setupDormantAndActiveOutOfStockProducts(brand)
        // a second visible option, so that hiding the low-activity one still leaves a second page
        productBuilderProvider.get()
            .setName("second active out of stock product")
            .setProductOptions(
                listOf(inventoryOption("ACTIVE-OOS-2", PUBLISHED, Product.BrandAvailability.OUT_OF_STOCK)),
            )
            .build(brand)

        val firstPage = fixture.getOptionInventories(
            GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 1),
                lowActivityProductsFilter = ONLY_FALSE,
            ),
        )

        assertThat(firstPage.nextRequest!!.lowActivityProductsFilter).isEqualTo(ONLY_FALSE)

        val secondPage = fixture.getOptionInventories(firstPage.nextRequest!!)

        assertThat(firstPage.options.map { it.brandCode } + secondPage.options.map { it.brandCode })
            .containsExactlyInAnyOrder("ACTIVE-OOS", "ACTIVE-OOS-2")
        assertThat(secondPage.paginationData!!.totalResults).isEqualTo(2)
        assertThat(secondPage.totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(2)
        assertThat(secondPage.totalResults).isEqualTo(2)
    }

    @Test
    fun `do not count draft products for the state totals`() {
        val product1 = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .setName("candles")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = UNPUBLISHED,
                    ),
                ),
            )
            .build(brand)
        assertThat(product1.lifecycleState).isEqualTo(DRAFT)

        productBuilderProvider.get()
            .setName("bags")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = UNPUBLISHED,
                    ),
                ),
            )
            .build(brand)

        val response = fixture.getOptionInventories()
        assertThat(response.totalResults).isEqualTo(2L)
        with(response.totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(1)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(0)
            assertThat(get(AVAILABILITY_UNPUBLISHED.toString())).isEqualTo(1)
        }
    }

    @Test
    fun `do not count soft deleted products for the state totals`() {
        productBuilderProvider.get()
            .setLifecycleState(SOFT_DELETED)
            .setName("candles")
            .build(brand)

        productBuilderProvider.get()
            .setName("bags")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = UNPUBLISHED,
                    ),
                ),
            )
            .build(brand)

        val response = fixture.getOptionInventories()
        assertThat(response.totalResults).isEqualTo(2L)
        with(response.totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(1)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(0)
            assertThat(get(AVAILABILITY_UNPUBLISHED.toString())).isEqualTo(1)
        }
    }
}

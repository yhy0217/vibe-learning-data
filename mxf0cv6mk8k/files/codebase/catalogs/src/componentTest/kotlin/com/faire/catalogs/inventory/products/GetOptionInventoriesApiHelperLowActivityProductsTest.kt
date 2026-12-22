package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819
import com.faire.catalogs.test.inventory.InventoryProductOptionFixtures.inventoryOption
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
import com.faire.proto.data.GetOptionInventoriesRequest.State.LOW_ACTIVITY_PRODUCTS
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_FALSE
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_TRUE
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
internal class GetOptionInventoriesApiHelperLowActivityProductsTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = fixture.seedBrandAndSignIn()
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819, true)
    }

    @Test
    fun `only false drops the rows, the out of stock count, and the all total together`() {
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_OUT_OF_STOCK,
                lowActivityProductsFilter = ONLY_FALSE,
            ),
        ) {
            assertThat(options.single().brandCode).isEqualTo("ACTIVE-OOS")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
        }
    }

    @Test
    fun `only true returns exactly the low activity rows with the out of stock badge agreeing`() {
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_OUT_OF_STOCK,
                lowActivityProductsFilter = ONLY_TRUE,
            ),
        ) {
            assertThat(options.single().brandCode).isEqualTo("DORMANT-OOS")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
        }
    }

    @Test
    fun `every mode is ignored while the dormant status setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819, false)
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        val onlyLowActivity = fixture.getOptionInventories(
            state = AVAILABILITY_OUT_OF_STOCK,
            lowActivityProductsFilter = ONLY_TRUE,
        )
        val onlyMeaningfulActivity = fixture.getOptionInventories(
            state = AVAILABILITY_OUT_OF_STOCK,
            lowActivityProductsFilter = ONLY_FALSE,
        )

        listOf(onlyLowActivity, onlyMeaningfulActivity).forEach { response ->
            with(response) {
                assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("DORMANT-OOS", "ACTIVE-OOS")
                assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(2)
                assertThat(totalResults).isEqualTo(2)
                assertThat(totalResultsByState).doesNotContainKey(LOW_ACTIVITY_PRODUCTS.toString())
            }
        }
    }

    @Test
    fun `only false keeps the out of stock count describing the rows when option lifecycle states are ignored`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, false)
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        with(
            fixture.getOptionInventories(
                optionLifecycleStates = listOf(DRAFT),
                lowActivityProductsFilter = ONLY_FALSE,
            ),
        ) {
            assertThat(options.single().brandCode).isEqualTo("ACTIVE-OOS")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
        }
    }

    @Test
    fun `only true keeps the out of stock count describing the rows when option lifecycle states are ignored`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, false)
        fixture.setupDormantAndActiveOutOfStockProducts(brand)

        with(
            fixture.getOptionInventories(
                optionLifecycleStates = listOf(DRAFT),
                lowActivityProductsFilter = ONLY_TRUE,
            ),
        ) {
            assertThat(options.single().brandCode).isEqualTo("DORMANT-OOS")
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(1)
        }
    }

    @Test
    fun `only false leaves an in stock option of a dormant eligible product alone`() {
        seedDormantEligibleProduct(
            name = "dormant in stock product",
            inventoryOption("DORMANT-IN", PUBLISHED, Product.BrandAvailability.IN_STOCK),
        )

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_IN_STOCK,
                lowActivityProductsFilter = ONLY_FALSE,
            ),
        ) {
            assertThat(options.single().brandCode).isEqualTo("DORMANT-IN")
            assertThat(totalResultsByState[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(0)
        }
    }

    @Test
    fun `only true returns nothing on the in stock tab, whose badge stays a cross-tab total`() {
        seedDormantEligibleProduct(
            name = "dormant in stock product",
            inventoryOption("DORMANT-IN", PUBLISHED, Product.BrandAvailability.IN_STOCK),
        )

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_IN_STOCK,
                lowActivityProductsFilter = ONLY_TRUE,
            ),
        ) {
            assertThat(options).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
            assertThat(totalResultsByState[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(1)
        }
    }

    @Test
    fun `only false leaves the preorder tab alone`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, true)
        seedDormantEligiblePreorderProduct()

        with(
            fixture.getOptionInventories(
                state = ORDERABILITY_PREORDER,
                lowActivityProductsFilter = ONLY_FALSE,
            ),
        ) {
            assertThat(options).hasSize(1)
            assertThat(totalResultsByState[ORDERABILITY_PREORDER.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(0)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(0)
        }
    }

    @Test
    fun `only true returns nothing on the preorder tab, which is carved out of the bucket`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, true)
        seedDormantEligiblePreorderProduct()

        with(
            fixture.getOptionInventories(
                state = ORDERABILITY_PREORDER,
                lowActivityProductsFilter = ONLY_TRUE,
            ),
        ) {
            assertThat(options).isEmpty()
            assertThat(totalResultsByState[ORDERABILITY_PREORDER.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(0)
        }
    }

    @Test
    fun `only false leaves the unpublished tab alone`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        seedDormantEligibleUnpublishedProduct()

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_UNPUBLISHED,
                lowActivityProductsFilter = ONLY_FALSE,
            ),
        ) {
            assertThat(options.single().brandCode).isEqualTo("DORMANT-UNPUB-OOS")
            assertThat(totalResultsByState[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(0)
        }
    }

    @Test
    fun `only true returns nothing on the unpublished tab, which is carved out of the bucket`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        seedDormantEligibleUnpublishedProduct()

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_UNPUBLISHED,
                lowActivityProductsFilter = ONLY_TRUE,
            ),
        ) {
            assertThat(options).isEmpty()
            assertThat(totalResultsByState[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(1)
            assertThat(totalResultsByState[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(0)
        }
    }

    private fun seedDormantEligibleProduct(name: String, vararg options: ProductOption) {
        val product = productBuilderProvider.get()
            .setName(name)
            .setProductOptions(options.toList())
            .build(brand)
        fixture.markProductDormantEligible(product.token!!.toToken())
    }

    private fun seedDormantEligiblePreorderProduct() {
        val preorderProduct = productBuilderProvider.get()
            .setName("dormant preorder product")
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .setPreorderable(true)
            .setAvailableUnits(0L)
            .build(brand)
        fixture.markProductDormantEligible(preorderProduct.token!!.toToken())
    }

    private fun seedDormantEligibleUnpublishedProduct() {
        seedDormantEligibleProduct(
            name = "dormant unpublished product",
            inventoryOption("DORMANT-PUB-IN", PUBLISHED, Product.BrandAvailability.IN_STOCK),
            inventoryOption("DORMANT-UNPUB-OOS", UNPUBLISHED, Product.BrandAvailability.OUT_OF_STOCK),
        )
    }
}

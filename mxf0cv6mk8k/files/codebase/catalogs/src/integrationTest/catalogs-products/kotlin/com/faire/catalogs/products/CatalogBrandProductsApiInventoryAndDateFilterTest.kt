package com.faire.catalogs.products
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.DateTimes.PACIFIC_TIMEZONE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.redOption
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogBrandProductsApiInventoryAndDateFilterTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var helperFactory: CatalogBrandProductsApiTestHelper.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var adminUserTester: AdminUserTester

    private lateinit var helper: CatalogBrandProductsApiTestHelper

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester

        categoryTestUtils.createTaxonomiesForTest()

        helper = helperFactory.create(brand, brandUser)
    }

    @Test
    fun `filter by inventory count`() {
        val draft11InventoryCountProductTokens = (1..3).map { index ->
            helper.createDraftProduct(
                redOptionAvailableUnits = 10,
                blueOptionAvailableUnits = 1,
                index = index,
            ).token
        }

        val draft23InventoryCountProductTokens = (4..6).map { index ->
            helper.createDraftProduct(
                redOptionAvailableUnits = 0,
                blueOptionAvailableUnits = 23,
                index = index,
            ).token
        }

        val active9InventoryCountProductTokens = (1..2).map { index ->
            helper.createActiveProduct(
                redOptionAvailableUnits = 1,
                blueOptionAvailableUnits = 8,
                index = index,
            ).token
        }

        val active23InventoryCountProductTokens = (3..4).map { index ->
            helper.createActiveProduct(
                redOptionAvailableUnits = 10,
                blueOptionAvailableUnits = 13,
                index = index,
            ).token
        }

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        intValue = 11,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draft11InventoryCountProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.LESS_THAN,
                        intValue = 12,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(draft11InventoryCountProductTokens + active9InventoryCountProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.GREATER_THAN,
                        intValue = 22,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(draft23InventoryCountProductTokens + active23InventoryCountProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }

        // test product's inventoryCount > 22 or inventoryCount = 11
        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.GREATER_THAN,
                        intValue = 22,
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        intValue = 11,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draft11InventoryCountProductTokens + draft23InventoryCountProductTokens + active23InventoryCountProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 6, active = 2)
        }

        val request5 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.ACTIVE,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.GREATER_THAN,
                        intValue = 22,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        // test product's state is active and inventoryCount > 22
        with(brandUser.getBrandProducts(request5)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                active23InventoryCountProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }
    }

    @Test
    fun `filter by inventory count does not include deleted product options`() {
        val product = helper.createActiveProduct(index = 1)
        brandUser.deleteProductOption(product.token!!, product.redOption().token!!)

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        intValue = 10,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.single().token).isEqualTo(product.token)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.GREATER_THAN,
                        intValue = 15,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products).isEmpty()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }

    @Test
    fun `filter by sku`() {
        val activeProductWithSkuBrandCodeTokens = (1..2).map { index ->
            helper.createActiveProduct(
                index = index,
                brandCode = "SKU-$index",
            ).token
        }

        val draftProductWithSkuBrandCodeTokens = (3..4).map { index ->
            helper.createDraftProduct(
                index = index,
                brandCode = "SKU-$index",
            ).token
        }

        val activeProduct = helper.createActiveProduct(index = 5, brandCode = "SSKU-5")

        // filter all products with brandCode start with SKU
        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.SKU,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.STARTS_WITH,
                        stringValue = "SKU",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                activeProductWithSkuBrandCodeTokens + draftProductWithSkuBrandCodeTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 2)
        }

        // filter all products with brandCode contain with SKU
        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.SKU,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.CONTAINS,
                        stringValue = "SKU",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                activeProductWithSkuBrandCodeTokens + draftProductWithSkuBrandCodeTokens + activeProduct.token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 3)
        }

        // filter all active products with brandCode start with SKU
        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.ACTIVE,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.SKU,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.STARTS_WITH,
                        stringValue = "SKU",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                activeProductWithSkuBrandCodeTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 2)
        }

        // filter all draft products with brandCode contain with SKU
        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.DRAFT,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.SKU,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.CONTAINS,
                        stringValue = "SKU",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProductWithSkuBrandCodeTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 3)
        }

        // filter all products with brandCode equal to SSKU-5
        val request5 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.SKU,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = "SSKU-5",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request5)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(listOf(activeProduct.token))
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }
    }

    @Test
    fun `filter by date added`() {
        clock.setNow(DateTime(2022, 3, 6, 0, 0, PACIFIC_TIMEZONE))

        val draftProductToken1 = helper.createDraftProduct(index = 1).token
        val activeProductToken1 = helper.createActiveProduct(index = 1).token

        // DateTime(2022, 3, 9, 0, 0, DateTimes.PACIFIC_TIMEZONE)
        clock.advance(3, TimeUnit.DAYS)

        val draftProductToken2 = helper.createDraftProduct(index = 2).token

        // DateTime(2022, 3, 14, 0, 0, DateTimes.PACIFIC_TIMEZONE)
        clock.advance(5, TimeUnit.DAYS)

        val activeProductToken2 = helper.createActiveProduct(index = 2).token

        // DateTime(2022, 3, 16, 0, 0, DateTimes.PACIFIC_TIMEZONE)
        clock.advance(2, TimeUnit.DAYS)

        val draftProductToken3 = helper.createDraftProduct(index = 3).token
        val activeProductToken3 = helper.createActiveProduct(index = 3).token

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 2, 6, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 4, 15, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProductToken1,
                activeProductToken1,
                draftProductToken2,
                activeProductToken2,
                draftProductToken3,
                activeProductToken3,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 3)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 2, 6, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 3, 11, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProductToken1,
                activeProductToken1,
                draftProductToken2,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 1)
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 3, 14, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 3, 19, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                activeProductToken2,
                draftProductToken3,
                activeProductToken3,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 1, active = 2)
        }

        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 3, 8, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 3, 10, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 3, 15, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 3, 17, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProductToken2,
                draftProductToken3,
                activeProductToken3,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 1)
        }

        val request5 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.LESS_THAN_OR_EQUAL_TO,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            null,
                            DateTime(2022, 3, 8, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request5)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(draftProductToken1, activeProductToken1)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 1, active = 1)
        }
    }

    @Test
    fun `filter by first ship date`() {
        clock.setNow(DateTime(2022, 3, 8, 0, 0, PACIFIC_TIMEZONE))

        // DateTime(2022, 4, 9, 0, 0, PACIFIC_TIMEZONE)
        // DateTime(2022, 5, 10, 0, 0, PACIFIC_TIMEZONE)
        // DateTime(2022, 6, 11, 0, 0, PACIFIC_TIMEZONE)
        val draftProductTokens = (1..3).map { index ->
            helper.createDraftProduct(
                preorderable = true,
                expectedShipDate = DateTime(2022, 3 + index, 8 + index, 0, 0, PACIFIC_TIMEZONE),
                index = index,
            ).token
        }

        // non-preorderable, does not have an expectedShipDate
        helper.createDraftProduct(index = 4)

        // DateTime(2022, 4, 9, 0, 0, PACIFIC_TIMEZONE)
        // DateTime(2022, 5, 10, 0, 0, PACIFIC_TIMEZONE)
        val activeProductTokens = (1..2).map { index ->
            helper.createActiveProduct(
                preorderable = true,
                expectedShipDate = DateTime(2022, 3 + index, 8 + index, 0, 0, PACIFIC_TIMEZONE),
                index = index,
            ).token
        }

        // non-preorderable, does not have an expectedShipDate
        helper.createActiveProduct(index = 3)

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 3, 20, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 6, 20, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(draftProductTokens + activeProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 4, 7, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 5, 6, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProductTokens[0],
                activeProductTokens[0],
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 1, active = 1)
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 5, 9, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 6, 19, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrder(draftProductTokens[1], draftProductTokens[2], activeProductTokens[1])
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 1)
        }

        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 4, 8, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 5, 8, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 6, 5, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 6, 17, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrder(draftProductTokens[0], activeProductTokens[0], draftProductTokens[2])
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 1)
        }
    }
}

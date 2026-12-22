package com.faire.catalogs.inventory.perftest

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.endpoint.UpdateOptionInventoriesAction
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.perftest.CatalogsWebProductionEnvironment
import com.faire.catalogs.products.perftest.ProductSavePerfTestModule
import com.faire.catalogs.products.perftest.ProductionSettingWriter
import com.faire.catalogs.products.perftest.SaveCostRecorder
import com.faire.catalogs.products.perftest.SaveCostReport
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.proto.data.UpdateOptionInventoriesRequest.OptionUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT = 10

private const val OPTIONS_PER_PRODUCT = 10

private const val CHANGED_OPTIONS_IN_PARTIAL_SAVE = 10

private const val INITIAL_AVAILABLE_UNITS = 100L

private const val WARM_UP_ON_HAND_UNITS = INITIAL_AVAILABLE_UNITS + 1

private const val RECORDED_ON_HAND_UNITS = INITIAL_AVAILABLE_UNITS + 2

private const val LOCATION_ON_HAND_UPDATE = "update product_option_location_on_hand_inventory_units"

private val AT_MOST_ONCE_PER_PRODUCT_STATEMENTS = listOf(
    LOCATION_ON_HAND_UPDATE,
    "select product_option_location_on_hand_inventory_units",
    "select product_option_units_sold",
)

private const val EVERY_OPTION_CHANGED_STATEMENT_BUDGET = 400

private const val FEW_OPTIONS_CHANGED_STATEMENT_BUDGET = 60

/**
 * Measures what one brand-portal inventory-page save costs catalogs-web: a POST to
 * `/api/catalogs/product-inventory/update` with on-hand counts for many options at once. Each scenario first saves a
 * warm-up count for every option, so the recorded save sees the steady state: inventory rows exist at the location
 * level.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class BulkOnHandInventoryUpdateSqlTest {
    @MiskTestModule
    private val module = ProductSavePerfTestModule

    @Inject
    private lateinit var saveCostRecorder: SaveCostRecorder

    @Inject
    private lateinit var productionEnvironment: CatalogsWebProductionEnvironment

    @Inject
    private lateinit var productionSettingWriter: ProductionSettingWriter

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        productionSettingWriter.writeAll(CatalogsInventorySetting)
        productionEnvironment.apply()
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `every option changed across ten products`() {
        val options = createProducts().flatMap { it.options }
        saveOnHandUnits(options, WARM_UP_ON_HAND_UNITS)

        val report = saveCostRecorder.record { saveOnHandUnits(options, RECORDED_ON_HAND_UNITS) }

        printReport("${options.size} changed options across $PRODUCT_COUNT products", report)
        for (statement in AT_MOST_ONCE_PER_PRODUCT_STATEMENTS) {
            assertThat(report.sql.count(statement))
                .describedAs(
                    "$statement should run once per product or chunk, not once per option. Zero means the " +
                        "statement was renamed and this guard checks nothing.",
                )
                .isBetween(1, PRODUCT_COUNT)
        }
        assertWithinStatementBudget(report, EVERY_OPTION_CHANGED_STATEMENT_BUDGET)
    }

    @Test
    fun `a few changed options in a save of every option across ten products`() {
        val options = createProducts().flatMap { it.options }
        saveOnHandUnits(options, WARM_UP_ON_HAND_UNITS)
        val changedOptions = options.take(CHANGED_OPTIONS_IN_PARTIAL_SAVE)

        val report = saveCostRecorder.record {
            saveOnHandUnits(
                onHandUnitsByOption = options.associateWith { option ->
                    if (option in changedOptions) RECORDED_ON_HAND_UNITS else WARM_UP_ON_HAND_UNITS
                },
            )
        }

        printReport("${changedOptions.size} changed of ${options.size} saved options", report)
        assertThat(report.sql.count(LOCATION_ON_HAND_UPDATE)).isPositive()
        assertWithinStatementBudget(report, FEW_OPTIONS_CHANGED_STATEMENT_BUDGET)
    }

    private fun createProducts(): List<Product> = List(PRODUCT_COUNT) {
        val productBuilder = productBuilderProvider.get()
        repeat(OPTIONS_PER_PRODUCT) { index ->
            productBuilder.addProductOption(listOf(ProductVariation(name = "Size", value_ = "size-$index"))) {
                availableUnits(INITIAL_AVAILABLE_UNITS)
            }
        }
        productBuilder.build(brand)
    }

    private fun saveOnHandUnits(options: List<ProductOption>, onHandUnits: Long) {
        saveOnHandUnits(options.associateWith { onHandUnits })
    }

    private fun saveOnHandUnits(onHandUnitsByOption: Map<ProductOption, Long>) {
        brandUser.action<UpdateOptionInventoriesAction>().updateOptionInventories(
            UpdateOptionInventoriesRequest(
                onHandUpdatesByToken = onHandUnitsByOption.entries.associate { (option, onHandUnits) ->
                    checkNotNull(option.token) to OptionUpdate(newQuantity = onHandUnits)
                },
                changedWith = Product.CreatedWith.BRAND_PORTAL_INVENTORY_PAGE,
            ),
        )
    }

    private fun assertWithinStatementBudget(report: SaveCostReport, budget: Int) {
        assertThat(report.sql.statements.size)
            .describedAs(
                "This save ran more SQL than its budget of $budget statements. Statements here run one after " +
                    "another, so a query added per option makes large brand-portal saves time out at the request " +
                    "deadline. Compare the printed report with the budget to find the statement that grew.",
            )
            .isLessThanOrEqualTo(budget)
    }

    private fun printReport(scenario: String, report: SaveCostReport) {
        println("$scenario\n${report.render()}")
    }
}

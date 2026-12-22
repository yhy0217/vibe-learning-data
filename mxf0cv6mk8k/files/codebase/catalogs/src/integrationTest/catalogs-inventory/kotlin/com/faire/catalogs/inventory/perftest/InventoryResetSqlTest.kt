package com.faire.catalogs.inventory.perftest

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.endpoint.InternalResetAvailableInventoryLevelsAction
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.perftest.CatalogsWebProductionEnvironment
import com.faire.catalogs.products.perftest.ProductSavePerfTestModule
import com.faire.catalogs.products.perftest.ProductionSettingWriter
import com.faire.catalogs.products.perftest.SaveCostRecorder
import com.faire.catalogs.products.perftest.SaveCostReport
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest.OptionInventory
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.testers.BaseServiceTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource.Companion.SHOP_INTEGRATION_SOURCE
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OPTIONS_PER_PRODUCT = 10

private const val SHOP_INTEGRATION_BATCH_SIZE = 100

private const val INITIAL_AVAILABLE_UNITS = 100L

private const val WARM_UP_AVAILABLE_UNITS = INITIAL_AVAILABLE_UNITS + 1

private const val RECORDED_AVAILABLE_UNITS = INITIAL_AVAILABLE_UNITS + 2

private const val LOCATION_ON_HAND_UPDATE = "update product_option_location_on_hand_inventory_units"

/**
 * Measures what one InternalResetAvailableInventoryLevels call costs catalogs-web, called the way shop-integration's
 * Shopify inventory sync calls it in production. Each scenario first pushes a warm-up count for every option, so the
 * recorded call sees the steady state: inventory rows exist at the location level.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InventoryResetSqlTest {
    @MiskTestModule
    private val module = ProductSavePerfTestModule

    @Inject
    private lateinit var saveCostRecorder: SaveCostRecorder

    @Inject
    private lateinit var productionEnvironment: CatalogsWebProductionEnvironment

    @Inject
    private lateinit var productionSettingWriter: ProductionSettingWriter

    @Inject
    private lateinit var shopIntegrationServiceTester: ShopIntegrationServiceTester

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        productionSettingWriter.writeAll(CatalogsInventorySetting)
        productionEnvironment.apply()
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `one changed option on a ten-option product`() {
        val options = createProduct().options
        resetAvailableUnits(options, WARM_UP_AVAILABLE_UNITS)

        val report = saveCostRecorder.record { resetAvailableUnits(options.take(1), RECORDED_AVAILABLE_UNITS) }

        printReport("one changed option on a ten-option product", report)
        assertThat(report.sql.count(LOCATION_ON_HAND_UPDATE)).isPositive()
    }

    @Test
    fun `one unchanged option on a ten-option product`() {
        val options = createProduct().options
        resetAvailableUnits(options, WARM_UP_AVAILABLE_UNITS)

        val report = saveCostRecorder.record { resetAvailableUnits(options.take(1), WARM_UP_AVAILABLE_UNITS) }

        printReport("one unchanged option on a ten-option product", report)
        assertThat(report.sql.count(LOCATION_ON_HAND_UPDATE)).isEqualTo(0)
    }

    @Test
    fun `every option of a ten-option product changed`() {
        val options = createProduct().options
        resetAvailableUnits(options, WARM_UP_AVAILABLE_UNITS)

        val report = saveCostRecorder.record { resetAvailableUnits(options, RECORDED_AVAILABLE_UNITS) }

        printReport("every option of a ten-option product changed", report)
        assertThat(report.sql.count(LOCATION_ON_HAND_UPDATE)).isPositive()
    }

    @Test
    fun `a full shop-integration batch of changed options across ten products`() {
        val options = List(SHOP_INTEGRATION_BATCH_SIZE / OPTIONS_PER_PRODUCT) { createProduct() }.flatMap { it.options }
        resetAvailableUnits(options, WARM_UP_AVAILABLE_UNITS)

        val report = saveCostRecorder.record { resetAvailableUnits(options, RECORDED_AVAILABLE_UNITS) }

        printReport("a full shop-integration batch of ${options.size} changed options across ten products", report)
        assertThat(report.sql.count(LOCATION_ON_HAND_UPDATE)).isPositive()
    }

    private fun createProduct(): Product {
        val productBuilder = productBuilderProvider.get()
        repeat(OPTIONS_PER_PRODUCT) { index ->
            productBuilder.addProductOption(listOf(ProductVariation(name = "Size", value_ = "size-$index"))) {
                availableUnits(INITIAL_AVAILABLE_UNITS)
            }
        }
        return productBuilder.build(brand)
    }

    private fun resetAvailableUnits(options: List<ProductOption>, availableUnits: Long) {
        shopIntegrationServiceTester.resetAvailableInventoryLevels(
            InternalResetAvailableInventoryLevelsRequest(
                brandToken = brand.token.id,
                inventoryUpdates = options.map { option ->
                    OptionInventory(
                        productOptionToken = checkNotNull(option.token),
                        availableQuantity = InventoryQuantity.fromNullableLong(availableUnits).toProto(),
                    )
                },
                changeSource = SHOP_INTEGRATION_SOURCE.toProto(),
            ),
        )
    }

    private fun printReport(scenario: String, report: SaveCostReport) {
        println("$scenario\n${report.render()}")
    }
}

/** Calls catalogs actions as the shop-integration service, inside an action scope on the calling thread. */
private class ShopIntegrationServiceTester @Inject constructor(
    override val actionScope: ActionScope,
    override val sessionDataProvider: TestSessionDataProvider,
    override val requestInformationProvider: TestActionScopedRequestInformationProvider,
    override val interceptorChainEmulator: InterceptorChainEmulator,
    override val webActionResponseMarshaller: WebActionResponseMarshaller,
    private val resetAction: InternalResetAvailableInventoryLevelsAction,
) : BaseServiceTester() {
    override val serviceName: String = "shop-integration"

    private val authenticatedResetAction by lazy { wrapAuthenticated(resetAction) }

    fun resetAvailableInventoryLevels(request: InternalResetAvailableInventoryLevelsRequest) {
        authenticatedResetAction.InternalResetAvailableInventoryLevels(request)
    }
}

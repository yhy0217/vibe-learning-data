package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.createProduct
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.catalogs.updateProduct
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.getOptionByName
import com.faire.product.redOption
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.Product.MerchandisingType.REGULAR
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.reflect.KProperty1

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
@Suppress("LargeClass")
internal class CatalogsProductSaleStateManagerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productInventoryManagerProvider: Provider<ProductInventoryManager>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productCreationSourceTestUtils: CatalogProductCreationSourceTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var productInventoryManager: ProductInventoryManager

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser

        productInventoryManager = brandUserTester.wrapAuthenticated(productInventoryManagerProvider.get())
    }

    @Test
    fun `products create as UNPUBLISHED by default`() {
        val productToCreate = buildRedBlueProduct(
            productLifecycleState = null,
            redOptionLifecycleState = PUBLISHED,
            blueOptionLifecycleState = UNPUBLISHED,
        )
        val createdProduct = catalogsCRUDApiHelper.createProduct(productToCreate, ProductCreationSource.adminBulkUpload)
        createdProduct.assertLifecycleState(UNPUBLISHED)
    }

    @Test
    fun `products create as the requested States`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = UNPUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                blueOptionLifecycleState = PUBLISHED,
            ),
            ProductCreationSource.adminBulkUpload,
        )
        product.assertLifecycleState(UNPUBLISHED)

        catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                blueOptionLifecycleState = PUBLISHED,
            ),
            ProductCreationSource.adminBulkUpload,
        ).assertLifecycleState(PUBLISHED)

        catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = SOFT_DELETED,
                redOptionLifecycleState = PUBLISHED,
                blueOptionLifecycleState = PUBLISHED,
            ),
            ProductCreationSource.adminBulkUpload,
        ).assertLifecycleState(SOFT_DELETED)

        assertThat(productCreationSourceTestUtils.findForProduct(product.token!!)).isEqualTo(
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(productCreationSourceTestUtils.findForProductOption(product.redOption().token!!)).isEqualTo(
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(productCreationSourceTestUtils.findForProductOption(product.blueOption().token!!)).isEqualTo(
            ProductCreationSource.adminBulkUpload,
        )
    }

    @Test
    @RunJobs
    fun `product source is recorded when source is provided`() {
        val source = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUserTester.getOwnerToken(),
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = null,
        )
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = UNPUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                blueOptionLifecycleState = UNPUBLISHED,
            ),
            source,
        )

        assertThat(productCreationSourceTestUtils.findForProduct(product.token!!)).isEqualTo(source)
        assertThat(productCreationSourceTestUtils.findForProductOption(product.redOption().token!!)).isEqualTo(source)
        assertThat(productCreationSourceTestUtils.findForProductOption(product.blueOption().token!!)).isEqualTo(source)
    }

    @Test
    fun `products create with states based on options`() {
        with(
            catalogsCRUDApiHelper.createProduct(
                buildRedBlueProduct(
                    productLifecycleState = PUBLISHED,
                    redOptionLifecycleState = UNPUBLISHED,
                    blueOptionLifecycleState = UNPUBLISHED,
                ),
                ProductCreationSource.adminBulkUpload,
            ),
        ) {
            redOption().assertLifecycleState(UNPUBLISHED)
            blueOption().assertLifecycleState(UNPUBLISHED)
            assertLifecycleState(UNPUBLISHED)
        }

        with(
            catalogsCRUDApiHelper.createProduct(
                buildRedBlueProduct(
                    productLifecycleState = PUBLISHED,
                    redOptionLifecycleState = PUBLISHED,
                    redOptionAvailableUnits = 0,
                    blueOptionLifecycleState = PUBLISHED,
                    blueOptionAvailableUnits = 10,
                ),
                ProductCreationSource.adminBulkUpload,
            ),
        ) {
            redOption().assertLifecycleState(
                PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = null,
                expectedBrandAvailability = OUT_OF_STOCK,
            )
            blueOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
        }

        with(
            catalogsCRUDApiHelper.createProduct(
                buildRedBlueProduct(
                    productLifecycleState = PUBLISHED,
                    redOptionLifecycleState = PUBLISHED,
                    redOptionAvailableUnits = 0,
                    blueOptionLifecycleState = PUBLISHED,
                    blueOptionAvailableUnits = 0,
                ),
                ProductCreationSource.adminBulkUpload,
            ),
        ) {
            redOption().assertLifecycleState(
                PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = null,
                expectedBrandAvailability = OUT_OF_STOCK,
            )
            blueOption().assertLifecycleState(
                PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = null,
                expectedBrandAvailability = OUT_OF_STOCK,
            )
            assertLifecycleState(
                PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = null,
                expectedBrandAvailability = OUT_OF_STOCK,
            )
        }
    }

    @Test
    fun `products update states based on options`() {
        val productToCreate = buildRedBlueProduct(
            productLifecycleState = PUBLISHED,
            redOptionLifecycleState = PUBLISHED,
            blueOptionLifecycleState = PUBLISHED,
        )
        var product = catalogsCRUDApiHelper.createProduct(productToCreate, ProductCreationSource.adminBulkUpload)

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = UNPUBLISHED,
                redOptionAvailableUnits = null,
                redOptionBackorderedUntilDate = null,
                blueOptionLifecycleState = UNPUBLISHED,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = null,
            ),
        )
        product.redOption().assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = IN_STOCK)
        product.blueOption().assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = IN_STOCK)
        product.assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = IN_STOCK)

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                redOptionBackorderedUntilDate = null,
                blueOptionLifecycleState = UNPUBLISHED,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = null,
            ),
        )
        product.redOption()
            .assertLifecycleState(
                PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = null,
                expectedBrandAvailability = OUT_OF_STOCK,
            )
        product.blueOption().assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = IN_STOCK)
        product.assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = null,
            expectedBrandAvailability = IN_STOCK,
        )

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                redOptionBackorderedUntilDate = null,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = null,
            ),
        )
        product.redOption().assertLifecycleState(
            expectedLifecycleState = PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = null,
            expectedBrandAvailability = OUT_OF_STOCK,
        )
        product.blueOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
        product.assertLifecycleState(PUBLISHED, isSalesPaused = false, expectedBrandAvailability = IN_STOCK)

        val backorderedDate = clock.currentTimeMillis() + 10000
        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionSaleState = SALES_PAUSED,
                redOptionAvailableUnits = 0,
                redOptionBackorderedUntilDate = backorderedDate,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = SALES_PAUSED,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = backorderedDate,
            ),
        )
        product.redOption().assertLifecycleState(
            expectedLifecycleState = PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
            expectedBrandAvailability = OUT_OF_STOCK,
        )
        product.blueOption().assertLifecycleState(
            expectedLifecycleState = PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
            expectedBrandAvailability = OUT_OF_STOCK,
        )
        product.assertLifecycleState(
            expectedLifecycleState = PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
            expectedBrandAvailability = OUT_OF_STOCK,
        )

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = UNPUBLISHED,
                redOptionSaleState = SALES_PAUSED,
                redOptionAvailableUnits = 0,
                redOptionBackorderedUntilDate = backorderedDate,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = SALES_PAUSED,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = backorderedDate,
            ),
        )
        product.redOption().assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = OUT_OF_STOCK)
        product.blueOption().assertLifecycleState(
            expectedLifecycleState = PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
            expectedBrandAvailability = OUT_OF_STOCK,
        )
        product.assertLifecycleState(
            expectedLifecycleState = PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
            expectedBrandAvailability = OUT_OF_STOCK,
        )
    }

    @Test
    fun `clearing inventory activates SALES_PAUSED`() {
        val productToCreate = buildRedBlueProduct(
            productLifecycleState = PUBLISHED,
            redOptionLifecycleState = PUBLISHED,
            redOptionAvailableUnits = 0,
            blueOptionLifecycleState = PUBLISHED,
            blueOptionAvailableUnits = 10,
        )
        var product = catalogsCRUDApiHelper.createProduct(productToCreate, ProductCreationSource.adminBulkUpload)

        assertThat(product.redOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.redOption().inStockQuantity).isQuantity(0L)
        assertThat(product.redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().inStockQuantity).isQuantity(10)
        assertThat(product.blueOption().brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.state).isEqualTo(FOR_SALE)
        assertThat(product.brandAvailability).isEqualTo(IN_STOCK)

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = null,
                redOptionBackorderedUntilDate = null,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = null,
            ),
        )
        assertThat(product.redOption().inStockQuantity).isQuantity(0L)
        assertThat(product.blueOption().inStockQuantity).isQuantity(10)

        // simulate inventory deletion by some operation
        productInventoryManager.updateOnHandInventory(
            productToken = product.token!!.toToken(),
            quantities = mapOf(
                product.blueOption().token!!.toToken<PRODUCT_OPTION>() to Untracked,
                product.redOption().token!!.toToken<PRODUCT_OPTION>() to Untracked,
            ),
        )

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                productSaleState = FOR_SALE,
                redOptionLifecycleState = PUBLISHED,
                redOptionSaleState = SALES_PAUSED,
                redOptionAvailableUnits = null,
                redOptionBackorderedUntilDate = null,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = FOR_SALE,
                blueOptionAvailableUnits = null,
                blueOptionBackorderedUntilDate = null,
            ),
        )
        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.redOption().inStockQuantity).isUntracked()
        assertThat(product.redOption().brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().inStockQuantity).isUntracked()
        assertThat(product.blueOption().brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.state).isEqualTo(FOR_SALE)
        assertThat(product.brandAvailability).isEqualTo(IN_STOCK)
    }

    @Test
    fun `options with backordered dates in the past have it cleared`() {
        val start = clock.currentDateTime()
        val startPlus1Day = start.plusDays(1).millis
        val startPlus10Days = start.plusDays(10).millis

        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionSaleState = SALES_PAUSED,
                redOptionAvailableUnits = -10L,
                redOptionBackorderedUntilDate = startPlus1Day,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = SALES_PAUSED,
                blueOptionAvailableUnits = -10L,
                blueOptionBackorderedUntilDate = startPlus10Days,
            ),
            ProductCreationSource.adminBulkUpload,
        )
            .withoutLegacyStateFields()
            .toBrandProductUpdate()

        val echoedProduct1 = catalogsCRUDApiHelper.updateProduct(product)
        with(echoedProduct1) {
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().backorderedUntilDate).isEqualTo(startPlus1Day)
            assertThat(redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().backorderedUntilDate).isEqualTo(startPlus10Days)
            assertThat(blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(backorderedUntilDate).isEqualTo(startPlus1Day)
            assertThat(brandAvailability).isEqualTo(OUT_OF_STOCK)
        }

        clock.advance(2, TimeUnit.DAYS)
        val echoedProduct2 = catalogsCRUDApiHelper.updateProduct(product)
        with(echoedProduct2) {
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().backorderedUntilDate).isNull()
            assertThat(redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().backorderedUntilDate).isEqualTo(startPlus10Days)
            assertThat(blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(backorderedUntilDate).isEqualTo(startPlus10Days)
            assertThat(brandAvailability).isEqualTo(OUT_OF_STOCK)
        }
    }

    @Test
    fun `options with backordered dates in the past have it cleared, even if not requested`() {
        val start = clock.currentDateTime()
        val startPlus1Day = start.plusDays(1).millis
        val startPlus10Days = start.plusDays(10).millis

        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionSaleState = FOR_SALE,
                redOptionAvailableUnits = -10L,
                redOptionBackorderedUntilDate = startPlus1Day,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = FOR_SALE,
                blueOptionAvailableUnits = -10L,
                blueOptionBackorderedUntilDate = startPlus10Days,
            ),
            ProductCreationSource.adminBulkUpload,
        ).withoutLegacyStateFields()
        with(product) {
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().backorderedUntilDate).isEqualTo(startPlus1Day)
            assertThat(redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().backorderedUntilDate).isEqualTo(startPlus10Days)
            assertThat(blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)

            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(backorderedUntilDate).isEqualTo(startPlus1Day)
            assertThat(brandAvailability).isEqualTo(OUT_OF_STOCK)
        }

        clock.advance(2, TimeUnit.DAYS)
        val updatedProduct1 = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionSaleState = FOR_SALE,
                redOptionAvailableUnits = -10L,
                redOptionBackorderedUntilDate = startPlus1Day,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = FOR_SALE,
                blueOptionAvailableUnits = -10L,
                blueOptionBackorderedUntilDate = startPlus10Days,
            ),
        )
        with(updatedProduct1) {
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().backorderedUntilDate).isNull()
            assertThat(redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().backorderedUntilDate).isEqualTo(startPlus10Days)
            assertThat(blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(backorderedUntilDate).isEqualTo(startPlus10Days)
            assertThat(brandAvailability).isEqualTo(OUT_OF_STOCK)
        }

        clock.advance(10, TimeUnit.DAYS)
        val updatedProduct2 = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionSaleState = FOR_SALE,
                redOptionAvailableUnits = -10L,
                redOptionBackorderedUntilDate = startPlus1Day,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionSaleState = FOR_SALE,
                blueOptionAvailableUnits = -10L,
                blueOptionBackorderedUntilDate = startPlus10Days,
            ),
        )
        with(updatedProduct2) {
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().backorderedUntilDate).isNull()
            assertThat(redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().backorderedUntilDate).isNull()
            assertThat(blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(backorderedUntilDate).isNull()
            assertThat(brandAvailability).isEqualTo(OUT_OF_STOCK)
        }
    }

    @Test
    fun `open sizing product sale state correctly maintained`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val optionColors = listOf("red", "red", "red", "blue", "blue", "blue")
        val optionSizes = listOf("S", "M", "L", "S", "M", "L")
        val product = BrandProductUpdate(
            brandToken = brand.token.id,
            name = "name",
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry("color", listOf("red", "blue")),
                    ProductVariationMap.Entry("size", listOf("S", "M", "L")),
                ),
            ),
            options = (0..5).map { idx ->
                BrandProductOptionUpdate(
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                    availableUnits = 12L,
                    variations = listOf(
                        ProductVariation("color", optionColors[idx]),
                        ProductVariation("size", optionSizes[idx]),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(10_00L, "USD"),
                            retailPrice = FaireMoney(20_00L, "USD"),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                )
            },
            perStyleMinOrderQuantity = 12L,
            unitMultiplier = 1L,
            images = listOf(Image(url = "https://example.com")),
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )

        val createdProduct = catalogsCRUDApiHelper.createProduct(product, ProductCreationSource.adminBulkUpload)
        with(createdProduct) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(options.map { it.state }).allMatch { it == FOR_SALE }
        }

        productInventoryManager.updateOnHandInventory(
            createdProduct.token!!.toToken(),
            mapOf(
                createdProduct.getOptionByName("red / S").token to Quantity(6L),
                createdProduct.getOptionByName("red / M").token to Quantity(6L),
                createdProduct.getOptionByName("red / L").token to Quantity(6L),
                createdProduct.getOptionByName("blue / S").token to Quantity(3L),
                createdProduct.getOptionByName("blue / M").token to Quantity(3L),
                createdProduct.getOptionByName("blue / L").token to Quantity(3L),
            ).mapKeys { it.key!!.toToken() },
        )
        var updatedProduct = brandUserTester.getProduct(createdProduct.token!!)

        with(updatedProduct) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / S").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / M").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / L").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / M").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / L").state).isEqualTo(SALES_PAUSED)
        }

        productInventoryManager.updateOnHandInventory(
            createdProduct.token!!.toToken(),
            mapOf(
                createdProduct.getOptionByName("red / S").token!!.toToken<PRODUCT_OPTION>() to Quantity(0L),
                createdProduct.getOptionByName("red / M").token!!.toToken<PRODUCT_OPTION>() to Quantity(4L),
                createdProduct.getOptionByName("red / L").token!!.toToken<PRODUCT_OPTION>() to Quantity(2L),
                createdProduct.getOptionByName("blue / S").token!!.toToken<PRODUCT_OPTION>() to Quantity(3L),
                createdProduct.getOptionByName("blue / M").token!!.toToken<PRODUCT_OPTION>() to Quantity(3L),
                createdProduct.getOptionByName("blue / L").token!!.toToken<PRODUCT_OPTION>() to Quantity(3L),
            ),
        )
        updatedProduct = brandUserTester.getProduct(createdProduct.token!!)

        with(updatedProduct) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("red / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("red / M").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("red / L").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / M").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / L").state).isEqualTo(SALES_PAUSED)
        }

        productInventoryManager.updateOnHandInventory(
            createdProduct.token!!.toToken(),
            mapOf(
                createdProduct.getOptionByName("red / S").token!!.toToken<PRODUCT_OPTION>() to Quantity(0L),
                createdProduct.getOptionByName("red / M").token!!.toToken<PRODUCT_OPTION>() to Quantity(3L),
                createdProduct.getOptionByName("red / L").token!!.toToken<PRODUCT_OPTION>() to Quantity(4L),
                createdProduct.getOptionByName("blue / S").token!!.toToken<PRODUCT_OPTION>() to Quantity(0L),
                createdProduct.getOptionByName("blue / M").token!!.toToken<PRODUCT_OPTION>() to Quantity(4L),
                createdProduct.getOptionByName("blue / L").token!!.toToken<PRODUCT_OPTION>() to Quantity(8L),
            ),
        )
        updatedProduct = brandUserTester.getProduct(createdProduct.token!!)

        with(updatedProduct) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("red / M").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("red / L").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / M").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / L").state).isEqualTo(FOR_SALE)
        }

        val createdProduct2 = catalogsCRUDApiHelper.createProduct(product, ProductCreationSource.adminBulkUpload)
        with(createdProduct2) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(options.map { it.state }).allMatch { it == FOR_SALE }
        }

        // If not all options have inventory, we will not update inventory for the whole style

        productInventoryManager.updateOnHandInventory(
            createdProduct2.token!!.toToken(),
            mapOf(
                createdProduct2.getOptionByName("red / S").token!!.toToken<PRODUCT_OPTION>() to Quantity(0L),
                createdProduct2.getOptionByName("red / M").token!!.toToken<PRODUCT_OPTION>() to Untracked,
                createdProduct2.getOptionByName("red / L").token!!.toToken<PRODUCT_OPTION>() to Untracked,
                createdProduct2.getOptionByName("blue / S").token!!.toToken<PRODUCT_OPTION>() to Quantity(3L),
                createdProduct2.getOptionByName("blue / M").token!!.toToken<PRODUCT_OPTION>() to Quantity(4L),
                createdProduct2.getOptionByName("blue / L").token!!.toToken<PRODUCT_OPTION>() to Untracked,
            ),
        )
        val updatedProduct2 = brandUserTester.getProduct(createdProduct2.token!!)

        with(updatedProduct2) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("red / M").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / L").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / S").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / M").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / L").state).isEqualTo(FOR_SALE)
        }

        val updatedProduct3 = brandUserTester.updateProduct(
            updatedProduct2.copy(
                options = listOf(
                    updatedProduct2.getOptionByName("red / S"),
                    updatedProduct2.getOptionByName("red / M").copy(
                        state = SALES_PAUSED,
                        backorderedUntilDate = clock.currentDateTime().plusDays(3)?.millis,
                    ),
                    updatedProduct2.getOptionByName("red / L"),
                    updatedProduct2.getOptionByName("blue / S"),
                    updatedProduct2.getOptionByName("blue / M"),
                    updatedProduct2.getOptionByName("blue / L").copy(lifecycleState = UNPUBLISHED),
                ),
            ),
        ).product!!

        with(updatedProduct3) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / S").state).isEqualTo(SALES_PAUSED) // O inventory
            assertThat(getOptionByName("red / M").state).isEqualTo(SALES_PAUSED) // backordered
            assertThat(getOptionByName("red / L").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / S").state).isEqualTo(SALES_PAUSED) // not enough total inventory
            assertThat(getOptionByName("blue / M").state).isEqualTo(SALES_PAUSED) // not enough total inventory
            assertThat(getOptionByName("blue / L").state).isEqualTo(NOT_FOR_SALE) // discontinued
        }
    }

    @Test
    fun `open sizing product sale state correctly maintained for negative inventory`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val optionSizes = listOf("S", "M", "L")
        val product = BrandProductUpdate(
            brandToken = brand.token.id,
            name = "name",
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry("size", optionSizes),
                ),
            ),
            options = (0..2).map { idx ->
                BrandProductOptionUpdate(
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                    availableUnits = 10L,
                    variations = listOf(ProductVariation("size", optionSizes[idx])),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(10_00L, "USD"),
                            retailPrice = FaireMoney(20_00L, "USD"),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                )
            },
            unitMultiplier = 1L,
            images = listOf(Image(url = "https://example.com")),
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )

        val createdProduct = catalogsCRUDApiHelper.createProduct(product, ProductCreationSource.adminBulkUpload)
        with(createdProduct) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(options.map { it.state }).allMatch { it == FOR_SALE }
        }

        productInventoryManager.updateOnHandInventory(
            createdProduct.token!!.toToken(),
            mapOf(
                createdProduct.getOptionByName("S").token!!.toToken<PRODUCT_OPTION>() to Quantity(-2L),
                createdProduct.getOptionByName("M").token!!.toToken<PRODUCT_OPTION>() to Quantity(0L),
                createdProduct.getOptionByName("L").token!!.toToken<PRODUCT_OPTION>() to Quantity(6L),
            ),
        )
        val updatedProduct = brandUserTester.getProduct(createdProduct.token!!)

        with(updatedProduct) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("M").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("L").state).isEqualTo(FOR_SALE)
        }

        val updatedProduct2 = brandUserTester.updateProduct(
            updatedProduct.copy(
                options = listOf(
                    updatedProduct.getOptionByName("S").copy(availableUnits = -2L),
                    updatedProduct.getOptionByName("M").copy(availableUnits = 0L),
                    updatedProduct.getOptionByName("L"),
                ),
                perStyleMinOrderQuantity = 1L,
                minOrderQuantity = 0L,
            ),
        ).product!!

        with(updatedProduct2) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("S").state).isEqualTo(SALES_PAUSED) // -2 inventory
            assertThat(getOptionByName("M").state).isEqualTo(SALES_PAUSED) // 0 inventory
            assertThat(getOptionByName("L").state).isEqualTo(FOR_SALE)
        }
    }

    @Test
    fun `product is out of stock if available inventory falls below minimum order quantity`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(3L)
            .setMinOrderQuantity(12L)
            .build(brand)
        val productOption = product.options.single()

        productInventoryManager.updateOnHandInventory(
            product.token!!.toToken(),
            mapOf(
                productOption.token!!.toToken<PRODUCT_OPTION>() to Quantity(33L),
            ),
        )

        with(brandUserTester.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(options.single().availableQuantity).isQuantity(33L)
        }

        // Still above min order quantity
        val updatedProduct1 = catalogsCRUDApiHelper.updateProduct(
            product = product.copy(
                options = listOf(
                    productOption.copy(
                        availableUnits = 21L,
                    ),
                ),
            ).toBrandProductUpdate(),
        )

        with(updatedProduct1) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(options.single().availableQuantity).isQuantity(21L)
        }

        // Below min order quantity
        val updatedProduct2 = catalogsCRUDApiHelper.updateProduct(
            product = product.copy(
                options = listOf(
                    productOption.copy(
                        availableUnits = 9L,
                    ),
                ),
            ).toBrandProductUpdate(),
        )

        with(updatedProduct2) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(options.single().availableQuantity).isQuantity(9L)
        }
    }

    @Test
    fun `open sizing product sale state is calculated by available inventory`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(10_00L)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "S"),
                    ProductVariation("size", "M"),
                    ProductVariation("size", "L"),
                ),
            )
            .setPerStyleMinOrderQuantity(12L)
            .build(brand)

        productInventoryManager.updateOnHandInventory(
            productToken = product.token!!.toToken(),
            quantities = product.options.associate { it.token!!.toToken<PRODUCT_OPTION>() to Quantity(12L) },
        )

        with(brandUserTester.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(options.map { it.state }).containsOnly(FOR_SALE)
            assertThat(options.map { it.availableQuantity }).containsOnly(Quantity(12))
        }

        // Red is for sale since total available count is 18 which is greater than 12.
        // Blue is paused since total available count is 9 which is less than 12.
        resetOnHandInventory(
            product,
            product.getOptionByName("red / S") to Quantity(6L),
            product.getOptionByName("red / M") to Quantity(6L),
            product.getOptionByName("red / L") to Quantity(6L),
            product.getOptionByName("blue / S") to Quantity(3L),
            product.getOptionByName("blue / M") to Quantity(3L),
            product.getOptionByName("blue / L") to Quantity(3L),
        )
        with(brandUserTester.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / S").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / M").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("red / L").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / M").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / L").state).isEqualTo(SALES_PAUSED)
        }

        // Red now also becomes sales paused since the total available count falls to 6 which is less than 12.
        resetOnHandInventory(
            product,
            product.getOptionByName("red / S") to Quantity(0L),
            product.getOptionByName("red / M") to Quantity(4L),
            product.getOptionByName("red / L") to Quantity(2L),
        )
        with(brandUserTester.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(options.map { it.state }).containsOnly(SALES_PAUSED)
        }

        // The total available count for blue is 21 which is greater than 12, so M and L are for sale.
        // S is not for sale because its available count is 0.
        resetOnHandInventory(
            product,
            product.getOptionByName("blue / S") to Quantity(0L),
            product.getOptionByName("blue / M") to Quantity(20L),
            product.getOptionByName("blue / L") to Quantity(1L),
        )

        with(brandUserTester.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / S").state).isEqualTo(SALES_PAUSED)
            assertThat(getOptionByName("blue / M").state).isEqualTo(FOR_SALE)
            assertThat(getOptionByName("blue / L").state).isEqualTo(FOR_SALE)
        }
    }

    private fun updateRedBlueProduct(
        product: Product,
        productLifecycleState: Product.LifecycleState?,
        productSaleState: State? = null,
        redOptionLifecycleState: Product.LifecycleState?,
        redOptionSaleState: State? = null,
        redOptionAvailableUnits: Long?,
        redOptionBackorderedUntilDate: Long?,
        blueOptionLifecycleState: Product.LifecycleState?,
        blueOptionSaleState: State? = null,
        blueOptionAvailableUnits: Long?,
        blueOptionBackorderedUntilDate: Long?,
    ): BrandProductUpdate {
        val brandProductUpdate = product.toBrandProductUpdate()
        return brandProductUpdate.copy(
            lifecycleState = productLifecycleState,
            state = productSaleState,
            options = listOf(
                brandProductUpdate.redOption().copy(
                    lifecycleState = redOptionLifecycleState,
                    state = redOptionSaleState,
                    availableUnits = redOptionAvailableUnits,
                    backorderedUntilDate = redOptionBackorderedUntilDate,
                ),
                brandProductUpdate.blueOption().copy(
                    lifecycleState = blueOptionLifecycleState,
                    state = blueOptionSaleState,
                    availableUnits = blueOptionAvailableUnits,
                    backorderedUntilDate = blueOptionBackorderedUntilDate,
                ),
            ),
        )
    }

    private fun buildRedBlueProduct(
        custom: Boolean = false,
        productLifecycleState: Product.LifecycleState?,
        productSaleState: State? = null,
        redOptionLifecycleState: Product.LifecycleState?,
        redOptionSaleState: State? = null,
        redOptionAvailableUnits: Long? = null,
        redOptionBackorderedUntilDate: Long? = null,
        blueOptionLifecycleState: Product.LifecycleState?,
        blueOptionSaleState: State? = null,
        blueOptionAvailableUnits: Long? = null,
        blueOptionBackorderedUntilDate: Long? = null,
    ): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brand.token.id,
            merchandisingType = if (custom) CUSTOM else REGULAR,
            name = "name",
            lifecycleState = productLifecycleState,
            state = productSaleState,
            variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("color", listOf("red", "blue")))),
            options = listOf(
                BrandProductOptionUpdate(
                    lifecycleState = redOptionLifecycleState,
                    state = redOptionSaleState,
                    availableUnits = redOptionAvailableUnits,
                    backorderedUntilDate = redOptionBackorderedUntilDate,
                    variations = listOf(ProductVariation("color", "red")),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(10_00L, "USD"),
                            retailPrice = FaireMoney(20_00L, "USD"),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                ),
                BrandProductOptionUpdate(
                    lifecycleState = blueOptionLifecycleState,
                    state = blueOptionSaleState,
                    availableUnits = blueOptionAvailableUnits,
                    backorderedUntilDate = blueOptionBackorderedUntilDate,
                    variations = listOf(ProductVariation("color", "blue")),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(10_00L, "USD"),
                            retailPrice = FaireMoney(20_00L, "USD"),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                ),
            ),
            images = listOf(Image(url = "https://example.com")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
        )
    }

    private val ProductOption.inStockQuantity: InventoryQuantity
        get() {
            return transactor.callPrimaryReadOnly { session ->
                val optionToken = token!!.toToken<PRODUCT_OPTION>()
                inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken)).getValue(optionToken).onHand
            }
        }

    private val ProductOption.availableQuantity: InventoryQuantity
        get() {
            return transactor.callPrimaryReadOnly { session ->
                val optionToken = token!!.toToken<PRODUCT_OPTION>()
                inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken)).getValue(optionToken).available
            }
        }

    private fun resetOnHandInventory(
        product: Product,
        vararg pairs: Pair<ProductOption, InventoryQuantity>,
    ) {
        productInventoryManager.updateOnHandInventory(
            productToken = product.token!!.toToken(),
            quantities = pairs.associate { (option, quantity) -> option.token!!.toToken<PRODUCT_OPTION>() to quantity },
        )
    }

    @Test
    fun `brand availability always uses available units`() {
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        with(product) {
            assertThat(redOption().brandAvailability).isEqualTo(IN_STOCK)
            assertThat(blueOption().brandAvailability).isEqualTo(IN_STOCK)
        }

        product = catalogsCRUDApiHelper.updateProduct(
            updateRedBlueProduct(
                product = product,
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                redOptionBackorderedUntilDate = null,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 5,
                blueOptionBackorderedUntilDate = null,
            ),
        )

        with(product) {
            assertThat(redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(blueOption().brandAvailability).isEqualTo(IN_STOCK)
        }
    }

    @Test
    fun `enabling allowSalesWhenOutOfStock without a lifecycle change rolls the product up to FOR_SALE`() {
        // Out-of-stock options with allowSalesWhenOutOfStock=false are SALES_PAUSED, so the product is SALES_PAUSED.
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 0,
            ),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.redOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.blueOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.state).isEqualTo(SALES_PAUSED)

        // Update only allowSalesWhenOutOfStock (and options, so their states are recomputed) - no lifecycleState.
        // Before the fix the options would flip to FOR_SALE but the product would stay stuck SALES_PAUSED.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                allowSalesWhenOutOfStock = true,
                fields = arrayOf(BrandProductUpdate::allowSalesWhenOutOfStock, BrandProductUpdate::options),
            ),
        )

        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.state).isEqualTo(FOR_SALE)
    }

    @Test
    fun `lowering minOrderQuantity below stock without a lifecycle change rolls the product up to FOR_SALE`() {
        // Options have stock (10) but a higher minimum order quantity (20), so they - and the product - are
        // SALES_PAUSED.
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ).copy(minOrderQuantity = 20L),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.redOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.blueOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.state).isEqualTo(SALES_PAUSED)

        // Lower the minimum order quantity below the in-stock quantity, with no lifecycleState in the mask. The options
        // become sufficiently stocked and flip to FOR_SALE; before the fix the product would stay stuck SALES_PAUSED.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                fields = arrayOf(BrandProductUpdate::minOrderQuantity, BrandProductUpdate::options),
            ).copy(minOrderQuantity = 5L),
        )

        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.state).isEqualTo(FOR_SALE)
    }

    @Test
    fun `raising minOrderQuantity above stock without a lifecycle change pauses the product`() {
        // Options are in stock (10) with a low minimum order quantity (5), so they - and the product - are FOR_SALE.
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ).copy(minOrderQuantity = 5L),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.state).isEqualTo(FOR_SALE)

        // Raise the minimum order quantity above the in-stock quantity, with no lifecycleState in the mask. The options
        // become insufficiently stocked and pause; the product must pause too.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                fields = arrayOf(BrandProductUpdate::minOrderQuantity, BrandProductUpdate::options),
            ).copy(minOrderQuantity = 20L),
        )

        assertThat(product.redOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.blueOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.state).isEqualTo(SALES_PAUSED)
    }

    @Test
    fun `updating an unrelated field without a lifecycle change leaves a FOR_SALE product FOR_SALE`() {
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.state).isEqualTo(FOR_SALE)

        // Update only the name - no options, no lifecycleState in the mask.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                fields = arrayOf(BrandProductUpdate::name),
            ).copy(name = "renamed"),
        )

        assertThat(product.name).isEqualTo("renamed")
        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.state).isEqualTo(FOR_SALE)
    }

    @Test
    fun `enabling allowSalesWhenOutOfStock without options in the mask rolls the product up to FOR_SALE`() {
        // Out-of-stock options (allowSalesWhenOutOfStock=false) are SALES_PAUSED, so the product is SALES_PAUSED.
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 0,
            ),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.state).isEqualTo(SALES_PAUSED)

        // Toggle allowSalesWhenOutOfStock with neither options nor lifecycleState in the mask - the FE sends only this
        // field. The per-option loop is skipped, so the option sale states must be re-derived for the product to roll
        // up; before this fix the product stayed stuck SALES_PAUSED.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                allowSalesWhenOutOfStock = true,
                fields = arrayOf(BrandProductUpdate::allowSalesWhenOutOfStock),
            ),
        )

        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.state).isEqualTo(FOR_SALE)
        // Availability is computed from inventory only (it does not yet honor allowSalesWhenOutOfStock), so with no
        // stock the recomputed option availability stays OUT_OF_STOCK even though the options are now FOR_SALE.
        assertThat(product.redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
        assertThat(product.blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
    }

    @Test
    fun `lowering minOrderQuantity without options in the mask rolls the product up to FOR_SALE`() {
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ).copy(minOrderQuantity = 20L),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.state).isEqualTo(SALES_PAUSED)
        // Stock (10) is below MOQ (20), so the options are also OUT_OF_STOCK.
        assertThat(product.redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
        assertThat(product.blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)

        // Lower MOQ below stock with only minOrderQuantity in the mask (no options). Sale state AND availability must
        // be re-derived even though the per-option loop is skipped.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                fields = arrayOf(BrandProductUpdate::minOrderQuantity),
            ).copy(minOrderQuantity = 5L),
        )

        assertThat(product.redOption().state).isEqualTo(FOR_SALE)
        assertThat(product.blueOption().state).isEqualTo(FOR_SALE)
        assertThat(product.state).isEqualTo(FOR_SALE)
        // Stock (10) now meets MOQ (5), so the recomputed option availability flips to IN_STOCK.
        assertThat(product.redOption().brandAvailability).isEqualTo(IN_STOCK)
        assertThat(product.blueOption().brandAvailability).isEqualTo(IN_STOCK)
    }

    @Test
    fun `raising minOrderQuantity without options in the mask pauses the product and marks options out of stock`() {
        var product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ).copy(minOrderQuantity = 5L),
            ProductCreationSource.adminBulkUpload,
        )
        assertThat(product.state).isEqualTo(FOR_SALE)
        assertThat(product.redOption().brandAvailability).isEqualTo(IN_STOCK)

        // Raise MOQ above stock with only minOrderQuantity in the mask (no options). Both the option sale state and the
        // option availability must be re-derived even though the per-option loop is skipped.
        product = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = product,
                fields = arrayOf(BrandProductUpdate::minOrderQuantity),
            ).copy(minOrderQuantity = 20L),
        )

        assertThat(product.redOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.blueOption().state).isEqualTo(SALES_PAUSED)
        assertThat(product.state).isEqualTo(SALES_PAUSED)
        assertThat(product.redOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
        assertThat(product.blueOption().brandAvailability).isEqualTo(OUT_OF_STOCK)
    }

    @Test
    fun `enabling allowSalesWhenOutOfStock on an open-sizing product without options in the mask rolls it up to FOR_SALE`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val product = BrandProductUpdate(
            brandToken = brand.token.id,
            name = "name",
            variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("size", listOf("S", "M")))),
            options = listOf("S", "M").map { size ->
                BrandProductOptionUpdate(
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                    availableUnits = 12L,
                    variations = listOf(ProductVariation("size", size)),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(10_00L, "USD"),
                            retailPrice = FaireMoney(20_00L, "USD"),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                )
            },
            perStyleMinOrderQuantity = 12L,
            unitMultiplier = 1L,
            images = listOf(Image(url = "https://example.com")),
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )
        val created = catalogsCRUDApiHelper.createProduct(product, ProductCreationSource.adminBulkUpload)
        assertThat(created.state).isEqualTo(FOR_SALE)

        // Drop aggregate inventory below the per-style MOQ so open-sizing pauses every option and the product.
        productInventoryManager.updateOnHandInventory(
            created.token!!.toToken(),
            mapOf(
                created.getOptionByName("S").token to Quantity(3L),
                created.getOptionByName("M").token to Quantity(3L),
            ).mapKeys { it.key!!.toToken() },
        )
        val paused = brandUserTester.getProduct(created.token!!)
        assertThat(paused.state).isEqualTo(SALES_PAUSED)

        val updated = catalogsCRUDApiHelper.updateProduct(
            updateWithoutLifecycleState(
                product = paused,
                allowSalesWhenOutOfStock = true,
                fields = arrayOf(BrandProductUpdate::allowSalesWhenOutOfStock),
            ),
        )

        assertThat(updated.state).isEqualTo(FOR_SALE)
        assertThat(updated.options.map { it.state }).allMatch { it == FOR_SALE }
    }

    /**
     * Builds an update for [product] whose [BrandProductUpdate.updateMask] contains only [fields] - importantly never
     * [BrandProductUpdate.lifecycleState] - so the update exercises the product-sale-state recompute that runs when the
     * lifecycle state is not part of the update.
     */
    private fun updateWithoutLifecycleState(
        product: Product,
        allowSalesWhenOutOfStock: Boolean? = null,
        fields: Array<KProperty1<BrandProductUpdate, *>>,
    ): BrandProductUpdate {
        require(fields.none { it == BrandProductUpdate::lifecycleState }) {
            "updateWithoutLifecycleState must not include lifecycleState in the mask"
        }
        return product.toBrandProductUpdate().copy(
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(properties = fields).build(),
        )
    }
}

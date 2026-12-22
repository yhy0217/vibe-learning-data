package com.faire.catalogs.products.perftest

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.endpoint.UpdateProductRPCAction
import com.faire.catalogs.products.internal.endpoint.ShopIntegrationUpdateProductOptionPricesApiHelper
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeHierarchy
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.JobSettings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val WARM_UP_SAVES = 1

private const val FEW_OPTIONS = 2

private const val MANY_OPTIONS = 10

private const val OPTION_AVAILABLE_UNITS = 100L

private const val WARM_UP_WHOLESALE_CENTS = 5_00L
private const val RECORDED_WHOLESALE_CENTS = 6_00L
private const val RETAIL_TO_WHOLESALE_RATIO = 2

private const val OPTION_INVENTORY_SELECT = "select product_option_available_inventory_units"
private const val LOCATION_INVENTORY_SELECT = "select product_option_location_available_inventory_units"

private const val CATEGORY_TREE_NODE_TAXONOMY_TYPE_SELECT = "select category_tree_node_taxonomy_types"

private const val CATEGORIZED_TAXONOMY_TYPE_NAME = "Wall Mirror"

private val CATEGORIZED_TAXONOMY_TYPE_PATHS = listOf("Home Decor|Mirrors|Wall Mirrors", "Furniture|Bathroom|Mirrors")

private val SHOPIFY_SYNC_SOURCE = ProductCreationSource(
    createdBy = Product.CreatedBy.BRAND,
    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
)

private val OPTIONS_MASK = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build()

private val OPTION_BRAND_CODE_MASK =
    FieldMaskBuilder<BrandProductOptionUpdate>().add(BrandProductOptionUpdate::brandCode).build()

private val ALLOW_SALES_WHEN_OUT_OF_STOCK_MASK =
    FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::allowSalesWhenOutOfStock).build()

private val TAXONOMY_TYPE_MASK = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::taxonomyType).build()

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductSaveSqlTest {
    @MiskTestModule
    private val module = ProductSavePerfTestModule

    @Inject
    private lateinit var saveCostRecorder: SaveCostRecorder

    @Inject
    private lateinit var productionEnvironment: CatalogsWebProductionEnvironment

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var updateProductOptionPricesApiHelper: ShopIntegrationUpdateProductOptionPricesApiHelper

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        productionEnvironment.apply()
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `one option create`() {
        repeat(WARM_UP_SAVES) { createOneOptionProduct() }

        val report = saveCostRecorder.record { createOneOptionProduct() }

        println(report.render())
        assertThat(report.sql.count("insert products")).isEqualTo(1)
        assertThat(report.sql.count("insert job_tickets")).isPositive()
        assertThat(report.sendBatchCalls).isNotEmpty()
        assertThat(report.publishes.sumOf { it.sendBatchCalls }).isEqualTo(report.sendBatchCalls.size)
        assertSearchIndexedSynchronously(report)
    }

    @Test
    fun `one option update from the brand portal`() {
        val product = createProductWithOptions(optionCount = 1)
        repeat(WARM_UP_SAVES) { index -> brandUser.updateProduct(product.copy(name = "warm-up $index")) }

        val report = saveCostRecorder.record { brandUser.updateProduct(product.copy(name = "recorded")) }

        println(report.render())
        assertSearchIndexedSynchronously(report)
    }

    @Test
    fun `one option create with default sqs sends`() {
        repeat(WARM_UP_SAVES) { createOneOptionProduct() }

        val catalogsProduction = saveCostRecorder.record { createOneOptionProduct() }
        settingsMutator.writeSingleValue(
            JobSettings.SQS_PUBLISH_MAX_PARALLEL_BATCHES,
            JobSettings.SQS_PUBLISH_MAX_PARALLEL_BATCHES.metadata.defaultValue,
        )
        val default = saveCostRecorder.record { createOneOptionProduct() }

        println("catalogs production sqs sends\n${catalogsProduction.render()}")
        println("default sqs sends\n${default.render()}")
        assertThat(default.sendBatchCalls).containsExactlyInAnyOrderElementsOf(catalogsProduction.sendBatchCalls)
        assertThat(default.publishes.map { it.sendBatchCalls })
            .isEqualTo(catalogsProduction.publishes.map { it.sendBatchCalls })
    }

    @Test
    fun `option inventory reads do not grow with option count when updating every option`() {
        val readsByOptionCount = optionInventoryReadsByOptionCount(
            warmUp = { product -> updateEveryOptionBrandCode(product, brandCodePrefix = "warm-up") },
            update = { product -> updateEveryOptionBrandCode(product, brandCodePrefix = "recorded") },
        )

        assertOptionInventoryReadsDoNotGrowWithOptionCount(readsByOptionCount)
    }

    @Test
    fun `option inventory reads do not grow with option count when updating allowSalesWhenOutOfStock`() {
        val readsByOptionCount = optionInventoryReadsByOptionCount(
            warmUp = { product -> updateAllowSalesWhenOutOfStock(product, allowSalesWhenOutOfStock = true) },
            update = { product -> updateAllowSalesWhenOutOfStock(product, allowSalesWhenOutOfStock = false) },
        )

        assertOptionInventoryReadsDoNotGrowWithOptionCount(readsByOptionCount)
    }

    @Test
    fun `option inventory reads do not grow with option count when syncing every option price`() {
        val readsByOptionCount = optionInventoryReadsByOptionCount(
            warmUp = { product -> syncEveryOptionPrice(product, wholesaleCents = WARM_UP_WHOLESALE_CENTS) },
            update = { product -> syncEveryOptionPrice(product, wholesaleCents = RECORDED_WHOLESALE_CENTS) },
        )

        assertOptionInventoryReadsDoNotGrowWithOptionCount(readsByOptionCount)
    }

    @Test
    fun `taxonomy type update reads the type's category tree nodes once`() {
        val product = createProductWithCategorizedTaxonomyType()
        repeat(WARM_UP_SAVES) { updateTaxonomyType(product) }

        val report = saveCostRecorder.record { updateTaxonomyType(product) }

        println(report.render())
        assertThat(report.sql.count(CATEGORY_TREE_NODE_TAXONOMY_TYPE_SELECT))
            .describedAs(categoryTreeNodeReadFailureMessage(report))
            .isEqualTo(1)
    }

    private fun assertSearchIndexedSynchronously(report: SaveCostReport) {
        assertThat(report.elasticsearchWrites)
            .describedAs(
                "Brand portal saves index the product before they return, but the saving thread wrote nothing to " +
                    "Elasticsearch. Check that the harness still binds the real search indexer and that " +
                    "BRAND_PORTAL_SINGLE_PRODUCT is still a synchronous indexing source in production.",
            )
            .isNotEmpty()
        assertThat(report.bulkCalls).isNotEmpty()
    }

    private fun createOneOptionProduct() {
        brandUser.createProduct(productBuilderProvider.get().getDraftProduct(brand.token.id))
    }

    /**
     * Runs [update] on a [FEW_OPTIONS] and a [MANY_OPTIONS] product and returns the inventory reads it made for each
     * option count. [warmUp] runs once per product first, so one-time lazy loads don't land in the recorded update.
     */
    private fun optionInventoryReadsByOptionCount(
        warmUp: (Product) -> Unit,
        update: (Product) -> Unit,
    ): Map<Int, Int> = listOf(FEW_OPTIONS, MANY_OPTIONS).associateWith { optionCount ->
        val product = createProductWithOptions(optionCount)
        warmUp(product)

        val report = saveCostRecorder.record { update(product) }

        println(report.render())
        report.sql.count(OPTION_INVENTORY_SELECT) + report.sql.count(LOCATION_INVENTORY_SELECT)
    }

    private fun assertOptionInventoryReadsDoNotGrowWithOptionCount(readsByOptionCount: Map<Int, Int>) {
        assertThat(readsByOptionCount.getValue(FEW_OPTIONS))
            .describedAs(
                "No $OPTION_INVENTORY_SELECT statements were recorded, so this guard checks nothing. " +
                    "If the inventory table or query changed, update OPTION_INVENTORY_SELECT to match it.",
            )
            .isPositive()
        assertThat(readsByOptionCount.getValue(MANY_OPTIONS))
            .describedAs(perOptionInventoryReadFailureMessage(readsByOptionCount))
            .isEqualTo(readsByOptionCount.getValue(FEW_OPTIONS))
    }

    private fun perOptionInventoryReadFailureMessage(readsByOptionCount: Map<Int, Int>): String {
        val observed = readsByOptionCount.entries.joinToString { (options, reads) -> "$options options: $reads reads" }
        return """
            |$OPTION_INVENTORY_SELECT ran more often on a bigger product ($observed).
            |This update path is reading inventory once per option again.
            |
            |Every UpdateProduct call (about 1.5M a day in production) and every shop integration price sync would pay
            |one extra database round trip per option inside the write transaction. Large catalog products have dozens
            |of options.
            |
            |Fix the read, not the test. Load every option's quantity in one query with
            |InventoryQuantityReader.getAvailableQuantitiesInSession and pass it down, the way
            |ProductManager.updateExistingOptions does.
            |
            |Do not make this pass by changing FEW_OPTIONS or MANY_OPTIONS, adding a tolerance, or replacing the
            |equality with an upper bound. Loosening this check needs a written justification in the PR and explicit
            |reviewer sign-off.
        """.trimMargin()
    }

    private fun categoryTreeNodeReadFailureMessage(report: SaveCostReport): String {
        val reads = report.sql.count(CATEGORY_TREE_NODE_TAXONOMY_TYPE_SELECT)
        return """
            |$CATEGORY_TREE_NODE_TAXONOMY_TYPE_SELECT ran $reads times while updating one product's taxonomy type.
            |
            |Every UpdateProduct call that sets a taxonomy type pays for this read inside its write transaction. Before the
            |reads were shared, catalogs-web ran it about 1.25M times a day, at about 8 ms each on prod-catalogs.
            |
            |Fix the read, not the test. RealProductTaxonomyTypeUpdater.updateTaxonomyType loads the nodes once and passes
            |them to LinkProductCategoryTreeNodeHelper and the non-resellable check. Keep new consumers on that list.
            |
            |If no reads were recorded, the update no longer reaches the taxonomy updater, so this guard checks nothing.
            |Update the request in updateTaxonomyType to match how UpdateProduct sets a taxonomy type.
        """.trimMargin()
    }

    private fun createProductWithCategorizedTaxonomyType(): Product {
        val productBuilder = productBuilderProvider.get().setTaxonomyType(CATEGORIZED_TAXONOMY_TYPE_NAME)
        val product = checkNotNull(brandUser.createProduct(productBuilder.getDraftProduct(brand.token.id)).product)
        val taxonomyTypeToken = checkNotNull(product.taxonomyType?.token).toToken<TAXONOMY_TYPE>()
        for (path in CATEGORIZED_TAXONOMY_TYPE_PATHS) {
            serviceEventFixture.createCategoryTreeHierarchy(pathIdentifier = path, leafTaxonomyTypeToken = taxonomyTypeToken)
        }
        return product
    }

    private fun updateTaxonomyType(product: Product) {
        updateProduct(
            BrandProductUpdate(
                brandToken = brand.token.id,
                token = product.token,
                taxonomyType = product.taxonomyType,
                updateMask = TAXONOMY_TYPE_MASK,
            ),
        )
    }

    private fun createProductWithOptions(optionCount: Int): Product {
        val productBuilder = productBuilderProvider.get()
        repeat(optionCount) { index ->
            productBuilder.addProductOption(listOf(ProductVariation(name = "Size", value_ = "size-$index"))) {
                availableUnits(OPTION_AVAILABLE_UNITS)
            }
        }
        return checkNotNull(brandUser.createProduct(productBuilder.getDraftProduct(brand.token.id)).product)
    }

    private fun updateEveryOptionBrandCode(product: Product, brandCodePrefix: String) {
        updateProduct(
            BrandProductUpdate(
                brandToken = brand.token.id,
                token = product.token,
                options = product.options.map { option ->
                    option.copy(brandCode = "$brandCodePrefix-${option.token}")
                        .toBrandProductOptionUpdate(updateMask = OPTION_BRAND_CODE_MASK)
                },
                updateMask = OPTIONS_MASK,
            ),
        )
    }

    private fun syncEveryOptionPrice(product: Product, wholesaleCents: Long) {
        val price = InternalProductOption.Price(
            wholesalePrice = moneyOf(wholesaleCents, currencyCode = "USD"),
            retailPrice = moneyOf(wholesaleCents * RETAIL_TO_WHOLESALE_RATIO, currencyCode = "USD"),
        )
        updateProductOptionPricesApiHelper.updateProductPrices(
            InternalUpdateProductOptionPricesRequest(
                productToken = product.token,
                optionPrices = product.options.associate { option ->
                    checkNotNull(option.token) to InternalProductOptionPricesUpdate(prices = listOf(price))
                },
            ),
        )
    }

    private fun updateAllowSalesWhenOutOfStock(product: Product, allowSalesWhenOutOfStock: Boolean) {
        updateProduct(
            BrandProductUpdate(
                brandToken = brand.token.id,
                token = product.token,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                updateMask = ALLOW_SALES_WHEN_OUT_OF_STOCK_MASK,
            ),
        )
    }

    private fun updateProduct(update: BrandProductUpdate) {
        brandUser.action<UpdateProductRPCAction>().UpdateProduct(
            UpdateProductRequest(product = update, source = SHOPIFY_SYNC_SOURCE),
        )
    }
}

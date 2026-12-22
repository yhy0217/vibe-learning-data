package com.faire.catalogs.bulk_products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.service.BrandBulkProductExportSizeChecker
import com.faire.catalogs.bulk_products.service.BrandCatalogIterator
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.PartitionBookmark
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.products.createAdminDelistedProduct
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.data.ProductListingQualityIssueType.LOW_IMAGE_COUNT
import com.faire.proto.data.ProductListingQualityIssueType.SHORT_DESCRIPTION
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator.CONTAINS
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.Comparator.GREATER_THAN
import com.faire.proto.product.BrandProductFilter.Comparator.LESS_THAN
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.CUSTOMIZABLE
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.FULFILLED_BY
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.INVENTORY_COUNT
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.IS_READY_TO_PUBLISH
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.LISTING_QUALITY_ISSUE
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.PREORDERABLE
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.SKU
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicLong

private const val TOTAL_PARTITIONING_OPTION_COUNT = 8
private const val STALE_SHIP_DATE_DAYS_AGO = 200
private const val STALE_SHIP_WINDOW_DAYS = 5
private val FAIRE_LOCATION_WRITER = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = Product.CreatedWith.FULFILLED_BY_FAIRE,
)

private object BrandCatalogPartitionerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandCatalogPartitionerComponentTest {
    @MiskTestModule
    private val module = BrandCatalogPartitionerComponentTestModule

    @Inject
    private lateinit var brandCatalogPartitioner: BrandCatalogPartitioner

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var brandCatalogIteratorFactory: BrandCatalogIterator.Factory

    @Inject
    private lateinit var brandBulkProductExportSizeChecker: BrandBulkProductExportSizeChecker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var publishReadinessFactory: DbCatalogProductPublishReadiness.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    private val originalGenerateRandomLong = Id.generateRandomLong

    private var originalExportMaxRows: Long = 0

    @BeforeEach
    fun setup() {
        val nextId = AtomicLong(ThreadLocalRandom.current().nextLong(1L shl 40, 1L shl 61))
        Id.generateRandomLong = { nextId.incrementAndGet() }
        brand = brandBuilderProvider.get().build()
        originalExportMaxRows = settings.get(BRAND_BULK_PRODUCTS_FILE_MAX_ROWS)
    }

    @AfterEach
    fun tearDown() {
        Id.generateRandomLong = originalGenerateRandomLong
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, originalExportMaxRows)
    }

    @Test
    fun `brand with 0 products`() {
        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(),
            maxOptionsPerPartition = 10_000,
        )

        assertThat(partitions).isEmpty()
    }

    @Test
    fun `partitioning with filters`() {
        val draft1 = seedProduct("Basic Product", lifecycleState = DRAFT)
        val draft2 = seedProduct("Basic Product 2", lifecycleState = DRAFT)
        seedProduct("Published Product")

        val draftPartitions = brandCatalogPartitioner.getPartitions(
            exportFilters(
                productFilters = BrandProductsFilterRequest(state = BrandProductsFilterRequest.StateCategory.DRAFT),
            ),
            maxOptionsPerPartition = 1,
        )

        assertThat(draftPartitions).containsExactly(
            Partition(start = draft1.bookmark(), end = draft1.bookmark()),
            Partition(start = draft2.bookmark(), end = draft2.bookmark()),
        )
    }

    @Test
    fun `product token partitioning`() {
        val product1 = seedProduct("Product A")
        val product2 = seedProduct("Product B")
        seedProduct("Product C")

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(productTokens = listOf(product1.token, product2.token)),
            maxOptionsPerPartition = 1,
        )

        assertThat(partitions).containsExactly(
            Partition(start = product1.bookmark(), end = product1.bookmark()),
            Partition(start = product2.bookmark(), end = product2.bookmark()),
        )
    }

    @Test
    fun `brand that meets max rows per sheet product options`() {
        val products = seedProductsForPartitioning()
        val productA = products[0]
        val productE = products[4]

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(),
            maxOptionsPerPartition = TOTAL_PARTITIONING_OPTION_COUNT,
        )

        assertThat(partitions).containsExactly(
            Partition(start = productA.bookmark(), end = productE.bookmark()),
        )
    }

    @Test
    fun `brand that exceeds max rows per sheet product options`() {
        val products = seedProductsForPartitioning()
        val productA = products[0]
        val productD = products[3]
        val productE = products[4]

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(),
            maxOptionsPerPartition = TOTAL_PARTITIONING_OPTION_COUNT - 1,
        )

        assertThat(partitions).containsExactly(
            Partition(start = productA.bookmark(), end = productD.bookmark()),
            Partition(start = productE.bookmark(), end = productE.bookmark()),
        )
    }

    @Test
    fun `stale products are not included`() {
        val sweaterA = seedProduct("Sweater A")
        val sweaterB = seedProduct("Sweater B")
        // Unpublished and past the discontinued-preorder-product staleness window, so it's excluded
        // from the default export even though its name matches the query.
        seedProduct(
            "Sweater C",
            lifecycleState = UNPUBLISHED,
            expectedShipDate = clock.currentDateTime().minusDays(STALE_SHIP_DATE_DAYS_AGO),
            expectedShipWindowDays = STALE_SHIP_WINDOW_DAYS,
        )

        val queryPartitions = brandCatalogPartitioner.getPartitions(
            exportFilters(
                productFilters = BrandProductsFilterRequest(query = "Sweater"),
                includeUnpublished = false,
            ),
            maxOptionsPerPartition = 1,
        )

        assertThat(queryPartitions).containsExactly(
            Partition(start = sweaterA.bookmark(), end = sweaterA.bookmark()),
            Partition(start = sweaterB.bookmark(), end = sweaterB.bookmark()),
        )
    }

    @Test
    fun `brand which has products with multiple options`() {
        val product1 = seedProduct("Product 1", optionCount = 5)
        val product2 = seedProduct("Product 2", optionCount = 2)
        val product3 = seedProductWithPartiallyDeletedOptions("Product 3", optionCount = 3, deletedOptionCount = 2)
        val product4a = seedProduct("Product 4", optionCount = 5)
        val product4b = seedProduct("Product 4", optionCount = 3)

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(includeUnpublished = false),
            maxOptionsPerPartition = 4,
        )

        assertThat(partitions).containsExactly(
            // product1 will all be in 1 partition even though it exceeds the limit
            Partition(start = product1.bookmark(), end = product1.bookmark()),
            // Product 3 doesn't overflow because it only has 1 non-deleted option
            Partition(start = product2.bookmark(), end = product3.bookmark()),
            // Product 4a will be in a new partition since including it in the previous partition would overflow.
            // It stays in its own partition even though it exceeds the limit so it's not split between partitions.
            Partition(start = product4a.bookmark(), end = product4a.bookmark()),
            // Product 4b will be in its own partition since it won't fit in the previous
            Partition(start = product4b.bookmark(), end = product4b.bookmark()),
        )
    }

    @Test
    fun `brand with products with same name`() {
        val product1 = seedProduct("Amazing product", optionCount = 3)
        val product2 = seedProduct("Amazing product", optionCount = 2)
        val product3 = seedProduct("Amazing product", optionCount = 2)
        val product4 = seedProduct("Amazing product", optionCount = 3)

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(includeUnpublished = false),
            maxOptionsPerPartition = 4,
        )

        assertThat(partitions).containsExactly(
            Partition(start = product1.bookmark(), end = product1.bookmark()),
            // Product 2 would cause partition1 to overflow, both 2 and 3 fit in partition 2
            Partition(start = product2.bookmark(), end = product3.bookmark()),
            // Product 4 gets its own partition
            Partition(start = product4.bookmark(), end = product4.bookmark()),
        )
    }

    @Test
    fun `inventory count filters sum units of non-deleted options`() {
        val fiveUnits = seedProductWithInventory(
            "Product A",
            onHandUnits = listOf(2, 3),
            softDeletedOnHandUnits = listOf(10),
        )
        val sixUnits = seedProductWithInventory("Product B", onHandUnits = listOf(6))
        val oneUnit = seedProductWithInventory("Product C", onHandUnits = listOf(1))

        assertThat(matchingProducts(inventoryCountFilter(EQUAL_TO, 5))).containsExactly(fiveUnits.bookmark())
        assertThat(matchingProducts(inventoryCountFilter(GREATER_THAN, 5))).containsExactly(sixUnits.bookmark())
        assertThat(
            matchingProducts(inventoryCountFilter(LESS_THAN, 2), inventoryCountFilter(GREATER_THAN, 5)),
        ).containsExactly(sixUnits.bookmark(), oneUnit.bookmark())
    }

    @Test
    fun `inventory count filters partition by product count instead of option count`() {
        val productA = seedProductWithInventory("Product A", onHandUnits = listOf(1, 1, 1))
        val productB = seedProductWithInventory("Product B", onHandUnits = listOf(1))

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(productFilters = brandProductFilters(inventoryCountFilter(GREATER_THAN, 0))),
            maxOptionsPerPartition = 2,
        )

        assertThat(partitions).containsExactly(Partition(start = productA.bookmark(), end = productB.bookmark()))
    }

    @Test
    fun `inventory count filters combine with other product filters`() {
        val matchingProduct = seedProductWithInventory("Blue Mug", onHandUnits = listOf(3))
        seedProductWithInventory("Red Mug", onHandUnits = listOf(3))
        seedProductWithInventory("Blue Mug Stand", onHandUnits = listOf(0))

        val nameFilter = BrandProductFilter(
            productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
            type = BrandProductFilter.Type.STRING,
            comparator = CONTAINS,
            stringValue = "Blue",
        )

        assertThat(
            matchingProducts(
                BrandProductsFilterRequest(
                    query = "Mug",
                    brandProductFilters = listOf(nameFilter, inventoryCountFilter(GREATER_THAN, 0)),
                ),
            ),
        ).containsExactly(matchingProduct.bookmark())
    }

    @Test
    fun `inventory count filters sum BRAND location units for brands reading from locations`() {
        val brandLocationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        val fiveUnits = seedProductWithInventory("Product A", onHandUnits = listOf(0, 0))
        val sixUnits = seedProductWithInventory("Product B", onHandUnits = listOf(5))
        seedLocationOnHand(fiveUnits, brandLocationToken, listOf(2, 3))
        seedLocationOnHand(fiveUnits, faireLocationToken, listOf(10, 10))
        seedLocationOnHand(sixUnits, brandLocationToken, listOf(6))

        assertThat(matchingProducts(inventoryCountFilter(EQUAL_TO, 5))).containsExactly(fiveUnits.bookmark())
        assertThat(matchingProducts(inventoryCountFilter(GREATER_THAN, 5))).containsExactly(sixUnits.bookmark())
    }

    @Test
    fun `inventory count filters ignore FAIRE location units when partitioning`() {
        val brandLocationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        val brandStocked = seedProductWithInventory("Product A", onHandUnits = listOf(1))
        val faireStocked = seedProductWithInventory("Product B", onHandUnits = listOf(4))
        seedLocationOnHand(brandStocked, brandLocationToken, listOf(1))
        seedLocationOnHand(faireStocked, brandLocationToken, listOf(0))
        seedLocationOnHand(faireStocked, faireLocationToken, listOf(4))

        val partitions = brandCatalogPartitioner.getPartitions(
            exportFilters(productFilters = brandProductFilters(inventoryCountFilter(GREATER_THAN, 0))),
            maxOptionsPerPartition = 1,
        )

        assertThat(partitions).containsExactly(Partition(start = brandStocked.bookmark(), end = brandStocked.bookmark()))
    }

    @Test
    fun `inventory count filters read BRAND location units for exported rows and the size check`() {
        val brandLocationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        val brandStocked = seedProductWithInventory("Product A", onHandUnits = listOf(1))
        val faireStocked = seedProductWithInventory("Product B", onHandUnits = listOf(4))
        seedLocationOnHand(brandStocked, brandLocationToken, listOf(1))
        seedLocationOnHand(faireStocked, brandLocationToken, listOf(0))
        seedLocationOnHand(faireStocked, faireLocationToken, listOf(4))
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, 1L)
        val filters = exportFilters(productFilters = brandProductFilters(inventoryCountFilter(GREATER_THAN, 0)))

        val exportedProductTokens = brandCatalogIteratorFactory.create(
            pageSize = 10,
            exportFilters = filters,
            sortBy = BulkProductsExportGenerator.SortBy.NAME_ASC,
            partition = null,
        ).asSequence().flatten().map { it.product.token!!.toToken<PRODUCT>() }.toList()

        assertThat(exportedProductTokens).containsExactly(brandStocked.token)
        assertThat(brandBulkProductExportSizeChecker.isExportTooLarge(filters)).isFalse()
    }

    @Test
    fun `exports brand and Faire location on hand separately`() {
        val brandLocationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        val product = seedProductWithInventory("Product A", onHandUnits = listOf(3))
        seedLocationOnHand(product, brandLocationToken, listOf(3))
        seedLocationOnHand(product, faireLocationToken, listOf(7))
        val optionToken = optionTokensOf(product.token).single()

        with(exportedProductInfo()) {
            assertThat(brandManagedOnHandQuantitiesByToken)
                .isEqualTo(mapOf(optionToken to InventoryQuantity.Quantity(3L)))
            assertThat(faireManagedOnHandQuantitiesByToken)
                .isEqualTo(mapOf(optionToken to InventoryQuantity.Quantity(7L)))
        }
    }

    @Test
    fun `query matches product names anywhere and option SKUs by prefix`() {
        val namedProduct = seedProduct("Blue Sweater")
        val skuProduct = seedProduct("Scarf", brandCode = "SWE-100")
        seedProduct("Hat", brandCode = "XSWE-200")

        assertThat(
            matchingProducts(BrandProductsFilterRequest(query = "Swe")),
        ).containsExactly(namedProduct.bookmark(), skuProduct.bookmark())
    }

    @Test
    fun `sku filter matches option brand codes`() {
        val matchingProduct = seedProduct("Product A", brandCode = "SKU-100")
        seedProduct("Product B", brandCode = "SKU-200")

        val skuFilter = BrandProductFilter(
            productViewColumn = SKU,
            type = BrandProductFilter.Type.STRING,
            comparator = CONTAINS,
            stringValue = "100",
        )

        assertThat(matchingProducts(skuFilter)).containsExactly(matchingProduct.bookmark())
    }

    @Test
    fun `customizable filters match products by active customizations`() {
        val customizable = seedProduct("Product A", customizable = true)
        val notCustomizable = seedProduct("Product B")

        assertThat(matchingProducts(customizableFilter(true))).containsExactly(customizable.bookmark())
        assertThat(matchingProducts(customizableFilter(false))).containsExactly(notCustomizable.bookmark())
        assertThat(
            matchingProducts(customizableFilter(true), customizableFilter(false)),
        ).containsExactly(customizable.bookmark(), notCustomizable.bookmark())
    }

    @Test
    fun `preorderable filters match products by non-deleted preorder options`() {
        val unpublishedPreorder = seedProduct("Product A", lifecycleState = UNPUBLISHED, optionCount = 2)
        markOptionsAsPreorder(optionTokensOf(unpublishedPreorder.token).take(1))
        val deletedPreorder = seedProduct("Product B", optionCount = 2)
        val deletedPreorderOptionTokens = optionTokensOf(deletedPreorder.token).take(1)
        markOptionsAsPreorder(deletedPreorderOptionTokens)
        softDeleteOptions(deletedPreorderOptionTokens)
        val immediate = seedProduct("Product C")

        assertThat(matchingProducts(preorderableFilter(true))).containsExactly(unpublishedPreorder.bookmark())
        assertThat(
            matchingProducts(preorderableFilter(false)),
        ).containsExactly(deletedPreorder.bookmark(), immediate.bookmark())
        assertThat(
            matchingProducts(preorderableFilter(true), preorderableFilter(false)),
        ).containsExactly(unpublishedPreorder.bookmark(), deletedPreorder.bookmark(), immediate.bookmark())
    }

    @Test
    fun `publish readiness filters match drafts by their readiness row`() {
        val readyDraft = seedProduct("Product A", lifecycleState = DRAFT)
        val draftMissingInfo = seedProduct("Product B", lifecycleState = DRAFT)
        val draftNotComputed = seedProduct("Product C", lifecycleState = DRAFT)
        val publishedWithLeftoverReadyRow = seedProduct("Product D")
        setPublishReadiness(readyDraft.token, isReadyToPublish = true)
        setPublishReadiness(publishedWithLeftoverReadyRow.token, isReadyToPublish = true)
        setPublishReadiness(draftMissingInfo.token, isReadyToPublish = false)
        setPublishReadiness(draftNotComputed.token, isReadyToPublish = null)

        assertThat(matchingProducts(publishReadinessFilter(true))).containsExactly(readyDraft.bookmark())
        assertThat(
            matchingProducts(publishReadinessFilter(false)),
        ).containsExactly(draftMissingInfo.bookmark(), draftNotComputed.bookmark())
    }

    @Test
    fun `listing quality issue filter matches products with an active issue of that type`() {
        val activeIssue = seedProduct("Product A")
        val inactiveIssue = seedProduct("Product B")
        val otherIssue = seedProduct("Product C")
        seedListingQualityIssue(activeIssue.token, SHORT_DESCRIPTION, active = true)
        seedListingQualityIssue(inactiveIssue.token, SHORT_DESCRIPTION, active = false)
        seedListingQualityIssue(otherIssue.token, LOW_IMAGE_COUNT, active = true)

        val issueFilter = BrandProductFilter(
            productViewColumn = LISTING_QUALITY_ISSUE,
            type = BrandProductFilter.Type.STRING,
            comparator = EQUAL_TO,
            stringValue = SHORT_DESCRIPTION.name,
        )

        assertThat(matchingProducts(issueFilter)).containsExactly(activeIssue.bookmark())
    }

    @Test
    fun `delisted products are excluded until relisted`() {
        val listed = seedProduct("Product A")
        val delisted = seedProduct("Product B")
        val relisted = seedProduct("Product C")
        val adminToken = Token.generate<USER>()
        delist(delisted.token, adminToken, relist = false)
        delist(relisted.token, adminToken, relist = true)

        assertThat(matchingProducts()).containsExactly(listed.bookmark(), relisted.bookmark())
    }

    @Test
    fun `state category filters`() {
        val active = seedProduct("Product A")
        val outOfStock = seedProduct("Product B", saleState = Product.State.SALES_PAUSED)
        val backordered = seedProduct(
            "Product C",
            saleState = Product.State.SALES_PAUSED,
            backorderedUntilDate = clock.currentDateTime().plusDays(10),
        )
        val unpublished = seedProduct("Product D", lifecycleState = UNPUBLISHED)
        val draft = seedProduct("Product E", lifecycleState = DRAFT)

        assertThat(matchingProducts(stateFilter(StateCategory.ACTIVE))).containsExactly(active.bookmark())
        assertThat(matchingProducts(stateFilter(StateCategory.OUT_OF_STOCK))).containsExactly(outOfStock.bookmark())
        assertThat(matchingProducts(stateFilter(StateCategory.BACKORDERED))).containsExactly(backordered.bookmark())
        assertThat(matchingProducts(stateFilter(StateCategory.INACTIVE))).containsExactly(unpublished.bookmark())
        assertThat(matchingProducts(stateFilter(StateCategory.DRAFT))).containsExactly(draft.bookmark())
    }

    @Test
    fun `fulfilled by Faire and brand filters together match all products`() {
        val brandFulfilled = seedProduct("Brand fulfilled product")
        val allFulfilledByFaire = seedProduct("All FBF product", optionCount = 2, fulfillmentStrategy = FULFILLED_BY_FAIRE)

        assertThat(matchingProducts(fulfilledByFilter(FULFILLED_BY_FAIRE), fulfilledByFilter(FULFILLED_BY_BRAND)))
            .containsExactlyInAnyOrder(brandFulfilled.bookmark(), allFulfilledByFaire.bookmark())
    }

    @Test
    fun `fulfilled by brand filter alone matches products with a brand-fulfilled option`() {
        val brandFulfilled = seedProduct("Brand fulfilled product")
        seedProduct("All FBF product", optionCount = 2, fulfillmentStrategy = FULFILLED_BY_FAIRE)

        assertThat(matchingProducts(fulfilledByFilter(FULFILLED_BY_BRAND)))
            .containsExactly(brandFulfilled.bookmark())
    }

    @Test
    fun `fulfilled by filters treat multi-location options as fulfilled by Faire`() {
        val brandFulfilled = seedProduct("Brand fulfilled product")
        val multiLocation = seedProduct("Multi-location product", fulfillmentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION)

        assertThat(matchingProducts(fulfilledByFilter(FULFILLED_BY_FAIRE))).containsExactly(multiLocation.bookmark())
        assertThat(matchingProducts(fulfilledByFilter(FULFILLED_BY_BRAND))).containsExactly(brandFulfilled.bookmark())
    }

    private fun matchingProducts(vararg filters: BrandProductFilter): List<PartitionBookmark> {
        return matchingProducts(brandProductFilters(*filters))
    }

    private fun matchingProducts(productFilters: BrandProductsFilterRequest? = null): List<PartitionBookmark> {
        return brandCatalogPartitioner.getPartitions(
            exportFilters(productFilters = productFilters),
            maxOptionsPerPartition = 1,
        ).map { it.start }
    }

    private fun brandProductFilters(vararg filters: BrandProductFilter): BrandProductsFilterRequest {
        return BrandProductsFilterRequest(brandProductFilters = filters.toList())
    }

    private fun stateFilter(state: StateCategory): BrandProductsFilterRequest = BrandProductsFilterRequest(state = state)

    private fun inventoryCountFilter(comparator: BrandProductFilter.Comparator, units: Long): BrandProductFilter = BrandProductFilter(
        productViewColumn = INVENTORY_COUNT,
        type = BrandProductFilter.Type.NUMBER,
        comparator = comparator,
        intValue = units,
    )

    private fun customizableFilter(customizable: Boolean): BrandProductFilter = BrandProductFilter(
        productViewColumn = CUSTOMIZABLE,
        type = BrandProductFilter.Type.BOOLEAN,
        comparator = EQUAL_TO,
        booleanValue = customizable,
    )

    private fun publishReadinessFilter(isReadyToPublish: Boolean): BrandProductFilter = BrandProductFilter(
        productViewColumn = IS_READY_TO_PUBLISH,
        type = BrandProductFilter.Type.BOOLEAN,
        comparator = EQUAL_TO,
        booleanValue = isReadyToPublish,
    )

    private fun setPublishReadiness(productToken: Token<PRODUCT>, isReadyToPublish: Boolean?) {
        val computedLaterThanAnyRecompute = DateTime(clock.currentTimeMillis()).plusHours(1)
        transactor.callPrimary { session ->
            val existing = ProductPublishReadinessQueries.findByTokenOrNull(session, productToken)
            when {
                isReadyToPublish == null -> existing?.let(session::delete)
                existing != null -> existing.update(isReadyToPublish, computedLaterThanAnyRecompute)
                else -> publishReadinessFactory.create(session, productToken, isReadyToPublish, computedLaterThanAnyRecompute)
            }
        }
    }

    private fun preorderableFilter(preorderable: Boolean): BrandProductFilter = BrandProductFilter(
        productViewColumn = PREORDERABLE,
        type = BrandProductFilter.Type.BOOLEAN,
        comparator = EQUAL_TO,
        booleanValue = preorderable,
    )

    private fun fulfilledByFilter(strategy: ProductOptionFulfillmentStrategy): BrandProductFilter = BrandProductFilter(
        productViewColumn = FULFILLED_BY,
        type = BrandProductFilter.Type.STRING,
        comparator = EQUAL_TO,
        stringValue = strategy.name,
    )

    private fun seedProductWithInventory(
        name: String,
        onHandUnits: List<Long>,
        softDeletedOnHandUnits: List<Long> = listOf(),
    ): SeededProduct {
        val unitsBySoftDeleted = onHandUnits.map { it to false } + softDeletedOnHandUnits.map { it to true }
        val seeded = seedProduct(name, optionCount = unitsBySoftDeleted.size)
        val optionTokens = optionTokensOf(seeded.token)
        inventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "seed-${seeded.token}",
            productToken = seeded.token,
            quantities = optionTokens.zip(unitsBySoftDeleted).map { (optionToken, unitsAndSoftDeleted) ->
                OptionQuantity(
                    productOptionToken = optionToken,
                    onHandQuantity = InventoryQuantity.Quantity(unitsAndSoftDeleted.first),
                    committedQuantity = null,
                )
            },
        )
        softDeleteOptions(optionTokens.zip(unitsBySoftDeleted).filter { it.second.second }.map { it.first })
        return seeded.copy(optionCount = onHandUnits.size)
    }

    private fun seedInventoryLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            when (managedBy) {
                InventoryLocationManagedBy.BRAND -> inventoryLocationService.findOrCreate(session, brand.token)
                InventoryLocationManagedBy.FAIRE -> inventoryLocationService.create(
                    session = session,
                    brandToken = brand.token,
                    brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                    managedBy = managedBy,
                )
            }.token
        }
    }

    private fun seedLocationOnHand(
        product: SeededProduct,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        unitsByOption: List<Long?>,
    ) {
        inventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "seed-${product.token}-$inventoryLocationToken",
            productToken = product.token,
            quantities = optionTokensOf(product.token).zip(unitsByOption).mapNotNull { (optionToken, units) ->
                units?.let { onHandUnits ->
                    OptionQuantity(
                        productOptionToken = optionToken,
                        onHandQuantity = InventoryQuantity.Quantity(onHandUnits),
                        committedQuantity = null,
                    )
                }
            },
            changeSource = FAIRE_LOCATION_WRITER,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun seedListingQualityIssue(
        productToken: Token<PRODUCT>,
        issueType: ProductListingQualityIssueType,
        active: Boolean,
    ) {
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productToken,
            issues = listOf(ListingQualityIssue(type = issueType, active = active)),
        )
    }

    private fun delist(productToken: Token<PRODUCT>, adminToken: Token<USER>, relist: Boolean) {
        serviceEventFixture.createAdminDelistedProduct(
            productToken = productToken,
            brandToken = brand.token,
            delistedByUserToken = adminToken,
            delistedAt = clock.currentDateTime(),
            relistedAt = if (relist) clock.currentDateTime() else null,
            relistedByUserToken = if (relist) adminToken else null,
        )
    }

    private fun seedProductsForPartitioning(): List<SeededProduct> = listOf(
        seedProduct("Product A", optionCount = 1),
        seedProduct("Product B", optionCount = 3),
        seedProduct("Product C", optionCount = 1),
        seedProduct("Product D", optionCount = 2),
        seedProduct("Product E", optionCount = 1),
    )

    private fun seedProduct(
        name: String,
        lifecycleState: Product.LifecycleState = PUBLISHED,
        saleState: Product.State = Product.State.FOR_SALE,
        optionCount: Int = 1,
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
        backorderedUntilDate: DateTime? = null,
        brandCode: String? = null,
        customizable: Boolean = false,
        fulfillmentStrategy: ProductOptionFulfillmentStrategy? = null,
    ): SeededProduct {
        val builder = productBuilderProvider.get()
            .setName(name)
            .setLifecycleState(if (lifecycleState == DRAFT) DRAFT else PUBLISHED)
            .setProductOptions(
                (0 until optionCount).map { index ->
                    ProductOption(
                        name = "Option $index",
                        brandCode = brandCode,
                        variations = listOf(ProductVariation("Option", "Option $index")),
                    )
                },
            )
        if (fulfillmentStrategy != null) {
            builder.withFulfillmentStrategy(fulfillmentStrategy)
        }
        if (customizable) {
            builder.addProductCustomization(
                ProductCustomization(
                    fieldName = "Monogram",
                    instructions = "Add your initials",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
        }
        val productToken = builder.build(brand).token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            if (lifecycleState == UNPUBLISHED) {
                dbProduct.states.unPublish()
            }
            if (saleState == Product.State.SALES_PAUSED) {
                dbProduct.states.setPublishedAndSalesPaused(clock, backorderedUntilDate)
            }
            if (expectedShipDate != null) {
                dbProduct.orderability.expectedShipDate = expectedShipDate
                dbProduct.orderability.expectedShipWindowDays = expectedShipWindowDays
            }
            session.update(dbProduct)
        }
        return SeededProduct(productToken, name, optionCount)
    }

    private fun seedProductWithPartiallyDeletedOptions(
        name: String,
        optionCount: Int,
        deletedOptionCount: Int,
    ): SeededProduct {
        val seeded = seedProduct(name, optionCount = optionCount)
        softDeleteOptions(optionTokensOf(seeded.token).take(deletedOptionCount))
        return seeded.copy(optionCount = optionCount - deletedOptionCount)
    }

    private fun optionTokensOf(productToken: Token<PRODUCT>): List<Token<PRODUCT_OPTION>> = transactor.callPrimaryReadOnly { session ->
        ProductQueries.findByToken(session, productToken).optionsIncludingDeleted
            .map { it.token }
            .sortedBy { it.id }
    }

    private fun softDeleteOptions(optionTokens: List<Token<PRODUCT_OPTION>>) {
        if (optionTokens.isEmpty()) return
        transactor.callPrimary { session ->
            for (optionToken in optionTokens) {
                val option = ProductOptionQueries.findByToken(session, optionToken)
                option.states.delete()
                session.update(option)
            }
        }
    }

    private fun markOptionsAsPreorder(optionTokens: List<Token<PRODUCT_OPTION>>) {
        transactor.callPrimary { session ->
            for (optionToken in optionTokens) {
                val option = ProductOptionQueries.findByToken(session, optionToken)
                option.orderability.orderabilityType = ProductOption.OrderabilityType.PREORDER
                session.update(option)
            }
        }
    }

    private fun SeededProduct.bookmark(): PartitionBookmark = PartitionBookmark(name, id())

    private fun SeededProduct.id(): Id<DbCatalogProduct> {
        return transactor.callPrimaryReadOnly { session -> ProductQueries.findIdByToken(session, token) }
    }

    private fun exportFilters(
        productTokens: List<Token<PRODUCT>>? = null,
        productFilters: BrandProductsFilterRequest? = null,
        includeUnpublished: Boolean? = true,
    ): ExportProductFilters = ExportProductFilters(
        brandToken = brand.token,
        currentTimeInMillis = clock.currentTimeMillis(),
        productTokens = productTokens,
        productFilters = productFilters,
        includeUnpublished = includeUnpublished,
    )

    private fun exportedProductInfo(): BrandCatalogIterator.CatalogProductInfo {
        return brandCatalogIteratorFactory.create(
            pageSize = 10,
            exportFilters = exportFilters(),
            sortBy = BulkProductsExportGenerator.SortBy.NAME_ASC,
            partition = null,
        ).asSequence().flatten().single()
    }

    private data class SeededProduct(val token: Token<PRODUCT>, val name: String, val optionCount: Int)
}

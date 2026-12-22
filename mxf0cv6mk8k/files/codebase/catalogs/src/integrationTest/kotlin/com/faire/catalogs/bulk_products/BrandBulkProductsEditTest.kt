package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.brand.updateBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PREORDERABLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.DeprecatedColumnException
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Image.Type.PRODUCT
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.Days
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val JEANS = "Jeans"
private const val BATMAN_CAPES = "Batman Capes"
private const val AWESOME_JEANS = "Awesome Jeans"
private const val INVENTORY_WARNING = "Inventory might have changed since the sheet was downloaded."

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsEditTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        listOf(BLANKET, JEANS).forEach { defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(it) }
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `products in the product sheet can be uploaded with only the identifier row included`() {
        val awesomeJeans = seedAwesomeJeans()
        val productSheetName = testBulkProductSheetCreator.withBrandScope(brandUser.getBrandToken()) {
            bulkUploaderLocalizedStrings.getProducts()
        }
        val identifierRowOnly = testBulkProductSheetCreator.editWorkbook(
            testBulkProductSheetCreator.exportProductSheetBytes(brandUser, listOf(awesomeJeans.token!!)),
        ) { workbook -> workbook.removeHeaderRows(productSheetName) }

        bulkImportRunResults.submitSpreadsheet(brandUser, identifierRowOnly)
            .assertOverview(productsUnchangedCount = 1L)
    }

    @Test
    @RunJobs
    fun `a new product image can be added`() {
        val batmanCapes = seedBatmanCapes()
        val originalHeroImage = batmanCapes.images.single { it.type == HERO }

        val result = submit(
            rows = listOf(
                batmanCapesRow(batmanCapes) + (PRODUCT_IMAGES to "${originalHeroImage.url} new-product-image-1.jpg"),
            ),
            imageNames = listOf("new-product-image-1.jpg"),
        )

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.successActions(BATMAN_CAPES)).containsOnly(ENTITY_UPDATED)
        with(result.product(BATMAN_CAPES).images) {
            assertThat(this).hasSize(batmanCapes.images.size + 1)
            assertThat(map { it.url }).containsAll(batmanCapes.images.map { it.url })
            val heroImage = single { it.type == HERO }
            assertThat(heroImage.url).isEqualTo(originalHeroImage.url)
            assertThat(heroImage.tags).isEqualTo(originalHeroImage.tags)
            assertThat(map { it.sequence }).isEqualTo((0..batmanCapes.images.size).map { it.toLong() })
        }
    }

    @Test
    @RunJobs
    fun `an unchanged row with multiple product images and an option image leaves images untouched`() {
        val awesomeJeans = seedAwesomeJeans()
        val smallOption = awesomeJeans.optionWithSize("S")

        val result = submit(
            listOf(
                awesomeJeansRow(awesomeJeans, size = "S") + mapOf(
                    PRODUCT_IMAGES to awesomeJeans.images.joinToString(" ") { it.url!! },
                    OPTION_IMAGE to smallOption.images.single().url!!,
                ),
            ),
        )

        result.assertOverview(productsUnchangedCount = 1L)
        assertThat(result.successActions(AWESOME_JEANS)).containsOnly(ENTITY_UNCHANGED)
        with(result.product(AWESOME_JEANS)) {
            assertThat(images).isEqualTo(awesomeJeans.images)
            assertThat(images.map { it.sequence }).isEqualTo(awesomeJeans.images.indices.map { it.toLong() })
            assertThat(optionWithSize("S").images.single()).isEqualTo(smallOption.images.single())
        }
    }

    @Test
    @RunJobs
    fun `an option image can be added`() {
        val awesomeJeans = seedAwesomeJeans()
        val originalImage = awesomeJeans.optionWithSize("S").images.single()
        val rows = exportRows(awesomeJeans).map { row ->
            if (row[OPTION_1_VALUE] == "S") row + (OPTION_IMAGE to "new-option-image.jpg") else row
        }

        val result = submit(rows = rows, imageNames = listOf("new-option-image.jpg"))

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.successActions(AWESOME_JEANS)).contains(ENTITY_UPDATED)
        with(result.product(AWESOME_JEANS)) {
            assertThat(options.filter { it.lifecycleState != SOFT_DELETED }).hasSize(3)
            assertThat(images).hasSize(awesomeJeans.images.size + 1)
            assertThat(images.map { it.url }).contains(originalImage.url)
            assertThat(images.map { it.sequence }).isEqualTo((0..awesomeJeans.images.size).map { it.toLong() })
            val smallOptionImage = optionWithSize("S").images.single()
            assertThat(smallOptionImage.url).isEqualTo(images.last().url)
            assertThat(smallOptionImage.token).isNotEqualTo(originalImage.token)
        }
    }

    @Test
    @RunJobs
    fun `an option can be deleted while options are added with Multiple syntax`() {
        val awesomeJeans = seedAwesomeJeans()
        val rows = exportRows(awesomeJeans).map { row ->
            when (row[OPTION_1_VALUE]) {
                "S" -> row + (OPTION_STATUS to "Deleted")
                "M" -> row + mapOf(OPTION_1_NAME to "Size|Multiple", OPTION_1_VALUE to "XL, XXL")
                else -> row
            }
        }

        val result = submit(rows)

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.successActions(AWESOME_JEANS).count { it == ENTITY_UPDATED }).isEqualTo(2)
        val liveOptionStates = result.product(AWESOME_JEANS).options
            .filter { it.lifecycleState != SOFT_DELETED }
            .associate { it.variations.single().value_ to it.lifecycleState }
        assertThat(liveOptionStates).isEqualTo(
            mapOf("M" to PUBLISHED, "L" to UNPUBLISHED, "XL" to PUBLISHED, "XXL" to PUBLISHED),
        )
    }

    @Test
    @RunJobs
    fun `tester price is exported blank for a product without testers`() {
        val awesomeJeans = seedAwesomeJeans()

        assertThat(exportRows(awesomeJeans).map { it[USD_TESTER_PRICE] }).isNotEmpty().containsOnly("")
    }

    @Test
    @RunJobs
    fun `edits to the faire managed on hand column are ignored on upload`() {
        serviceEventFixture.updateBrand(brandUser.getBrandToken()) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_US)
        }
        val awesomeJeans = seedAwesomeJeans()
        val rows = exportRows(awesomeJeans).map { row ->
            assertThat(row).containsKey(FAIRE_MANAGED_ON_HAND)
            row + (FAIRE_MANAGED_ON_HAND to "12")
        }

        val result = submit(rows)

        result.assertOverview(productsUnchangedCount = 1L)
    }

    @Test
    @RunJobs
    fun `inventory changes give warnings when the sheet is out of date`() {
        val awesomeJeans = seedAwesomeJeans()
        val exportedRows = exportRows(awesomeJeans)
        fun rowsWith(vararg changes: Pair<ProductColumnIdentifier, String>): List<Map<ProductColumnIdentifier, Any>> {
            return exportedRows.mapIndexed { index, row -> if (index == 0) row + changes else row }
        }

        submit(rowsWith(ON_HAND_INVENTORY to "15")).assertOverview(productsUpdatedCount = 1L)

        assertInventoryWarning(
            submit(rowsWith(ON_HAND_INVENTORY to "18")).assertOverview(
                productsUpdatedCount = 1L,
                productsWithWarningsCount = 1L,
            ),
        )
        assertInventoryWarning(
            submit(rowsWith(ON_HAND_INVENTORY to "18")).assertOverview(
                productsUnchangedCount = 1L,
                productsWithWarningsCount = 1L,
            ),
        )
        submit(rowsWith(ON_HAND_INVENTORY to "18", ON_HAND_INVENTORY_ORIGINAL to "18"))
            .assertOverview(productsUnchangedCount = 1L)
        assertInventoryWarning(
            submit(rowsWith(ON_HAND_INVENTORY to "18", ON_HAND_INVENTORY_ORIGINAL to "")).assertOverview(
                productsUnchangedCount = 1L,
                productsWithWarningsCount = 1L,
            ),
        )
        assertInventoryWarning(
            submit(rowsWith(ON_HAND_INVENTORY to "19", ON_HAND_INVENTORY_ORIGINAL to "")).assertOverview(
                productsUpdatedCount = 1L,
                productsWithWarningsCount = 1L,
            ),
        )
    }

    @Test
    fun `sheets with the deprecated available inventory columns cannot be built for import`() {
        assertThatThrownBy { submit(listOf(mapOf(INVENTORY to "10"))) }
            .isInstanceOf<DeprecatedColumnException>()
            .hasMessage(
                "The Inventory column is no longer used. Download the latest template, copy your products into it, and upload again.",
            )
        assertThatThrownBy { submit(listOf(mapOf(INVENTORY_ORIGINAL to "10"))) }
            .isInstanceOf<DeprecatedColumnException>()
            .hasMessage(
                "The Inventory (Read Only) column is no longer used. Download the latest template, copy your products into it, and " +
                    "upload again.",
            )
    }

    @Test
    @RunJobs
    fun `an on hand inventory change between imports gives a warning`() {
        val awesomeJeans = seedAwesomeJeans()
        val exportedRows = exportRows(awesomeJeans)
        val optionToken = awesomeJeans.optionWithSize(exportedRows[0][OPTION_1_VALUE]!!)
            .token!!
            .toToken<PRODUCT_OPTION>()
        fun rowsWithOnHand(units: String): List<Map<ProductColumnIdentifier, Any>> {
            return exportedRows.mapIndexed { index, row ->
                if (index == 0) row + (ON_HAND_INVENTORY to units) else row
            }
        }
        orderInventoryTestUtils.resetCommittedUnits(optionToken, committedUnits = 2L)

        submit(rowsWithOnHand("15")).assertOverview(productsUpdatedCount = 1L)

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = optionToken,
            expectedOnHandUnits = 15L,
            expectedCommittedUnits = 2L,
            expectedAvailableUnits = 13L,
        )

        assertInventoryWarning(
            submit(rowsWithOnHand("18")).assertOverview(productsUpdatedCount = 1L, productsWithWarningsCount = 1L),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = optionToken,
            expectedOnHandUnits = 18L,
            expectedCommittedUnits = 2L,
            expectedAvailableUnits = 16L,
        )
    }

    @Test
    @RunJobs
    fun `an incorrect image sequence still allows product images to be updated`() {
        val created = submit(
            rows = listOf(
                mapOf(
                    PRODUCT_NAME_ENGLISH to "Random Capes",
                    STATUS_V2 to "Draft",
                    PRODUCT_TYPE to BLANKET,
                    CASE_QUANTITY to 6,
                    MINIMUM_ORDER_QUANTITY to 6,
                    PRODUCT_IMAGES to "blank.png",
                    MIN_ORDER_QUANTITY_TYPE to "Case Pack",
                ),
            ),
            imageNames = listOf("blank.png"),
        ).product("Random Capes")
        setStoredImageSequence(created, sequence = 1L)
        val heroImageUrl = created.images.single().url

        val result = submit(
            rows = exportRows(created).map { row ->
                row + mapOf(OPTION_IMAGE to "shield.png", PRODUCT_IMAGES to "sword.png")
            },
            imageNames = listOf("sword.png", "shield.png"),
        )

        with(result.product("Random Capes").images) {
            assertThat(map { it.sequence }).containsExactly(0L, 1L)
            assertThat(map { it.url }).doesNotContain(heroImageUrl)
        }
    }

    @Test
    @RunJobs
    fun `a product with mixed preorder and available to ship options can be created`() {
        val capeFields = mapOf(
            STATUS_V2 to "Draft",
            PRODUCT_NAME_ENGLISH to "Cape",
            PRODUCT_TYPE to BLANKET,
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 18,
            OPTION_1_NAME to "Size",
        )

        val result = submit(
            listOf(
                capeFields + mapOf(
                    OPTION_1_VALUE to "S",
                    PREORDERABLE to "Yes",
                    SHIP_BY_START_DATE to "2016-01-03",
                    SHIP_BY_END_DATE to "2016-01-10",
                    ORDER_BY_DATE to "2016-01-02",
                    KEEP_ACTIVE_PAST_ORDER_BY_DATE to "Yes",
                ),
                capeFields + mapOf(
                    OPTION_1_VALUE to "M",
                    PREORDERABLE to "Yes",
                    SHIP_BY_START_DATE to "2016-06-03",
                    SHIP_BY_END_DATE to "2016-07-10",
                ),
                capeFields + (OPTION_1_VALUE to "L"),
            ),
        )

        result.assertOverview(productsDraftCreatedCount = 1L, productsWithWarningsCount = 1L)
        assertThat(result.successActions("Cape")).containsOnly(ENTITY_CREATED_DRAFT)
        with(result.product("Cape")) {
            assertThat(lifecycleState).isEqualTo(DRAFT)
            val smallOption = optionWithSize("S")
            assertThat(smallOption.orderabilityType).isEqualTo(PREORDER)
            assertThat(smallOption.expectedShipDate).isEqualTo(DateTime(2016, 1, 3, 12, 59, 59, 0).millis)
            assertThat(smallOption.expectedShipWindowDays!!.toInt())
                .isEqualTo(Days.daysBetween(DateTime(2016, 1, 3, 0, 0), DateTime(2016, 1, 10, 0, 0)).days)
            val mediumOption = optionWithSize("M")
            assertThat(mediumOption.orderabilityType).isEqualTo(PREORDER)
            assertThat(mediumOption.expectedShipDate).isEqualTo(DateTime(2016, 6, 3, 12, 59, 59, 0).millis)
            assertThat(mediumOption.expectedShipWindowDays!!.toInt())
                .isEqualTo(Days.daysBetween(DateTime(2016, 6, 3, 0, 0), DateTime(2016, 7, 10, 0, 0)).days)
            assertThat(mediumOption.stopSellingAt).isEqualTo(mediumOption.expectedShipDate)
            val largeOption = optionWithSize("L")
            assertThat(largeOption.orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(largeOption.expectedShipDate).isNull()
            assertThat(largeOption.expectedShipWindowDays).isNull()
            assertThat(largeOption.stopSellingAt).isNull()
        }
    }

    @Test
    @RunJobs
    fun `hero images are deduplicated when the product has two hero images stored`() {
        val product = createProductWithTwoImages("Duplicate Hero Product")
        markStoredImagesAsHero(product)
        val storedImageUrls = product.images.mapNotNull { it.url }.joinToString(" ")

        val result = submit(listOf(twoImageProductRow(product, storedImageUrls)))

        assertThat(result.englishMessagesByProductName()).isEmpty()
        assertSingleHeroImage(result.product("Duplicate Hero Product"))
    }

    @Test
    @RunJobs
    fun `the upload succeeds when the product image cell lists the existing hero after a non-hero image`() {
        val product = createProductWithTwoImages("Sheet-Triggered Hero Bug Product")
        val heroUrl = product.images.single { it.type == HERO }.url
        val nonHeroUrl = product.images.single { it.type != HERO }.url

        val result = submit(listOf(twoImageProductRow(product, "$nonHeroUrl $heroUrl")))

        assertThat(result.englishMessagesByProductName()).isEmpty()
        assertSingleHeroImage(result.product("Sheet-Triggered Hero Bug Product"))
    }

    @Test
    @RunJobs
    fun `missing price columns imply no-op on edit`() {
        val awesomeJeans = seedAwesomeJeans()
        val priceColumns = setOf(
            USD_PRICE_RETAIL,
            USD_PRICE_WHOLESALE,
            CAD_PRICE_RETAIL,
            CAD_PRICE_WHOLESALE,
            GBP_PRICE_RETAIL,
            GBP_PRICE_WHOLESALE,
            EUR_PRICE_RETAIL,
            EUR_PRICE_WHOLESALE,
        )

        val result = submit(exportRows(awesomeJeans).map { row -> row.filterKeys { it !in priceColumns } })

        assertThat(result.englishMessagesByProductName()).isEmpty()
        result.assertOverview(productsUnchangedCount = 1L)
    }

    @Test
    @RunJobs
    fun `a tester price of zero can be set`() {
        val jeans = productBuilderProvider.get().setName(JEANS).setLifecycleState(PUBLISHED).build(brandUser.brand)

        val result = submit(
            listOf(mapOf(PRODUCT_NAME_ENGLISH to JEANS, PRODUCT_TOKEN to jeans.token!!, USD_TESTER_PRICE to "$0")),
        )

        with(result.product(JEANS)) {
            assertThat(testerPriceCents).isEqualTo(0L)
            assertThat(testerPrice!!.amountCents).isEqualTo(0L)
            assertThat(options.single().hasTesters).isTrue()
        }
    }

    private fun seedBatmanCapes(): Product {
        return submit(
            rows = listOf(batmanCapesFields() + (PRODUCT_IMAGES to "batman-hero.jpg")),
            imageNames = listOf("batman-hero.jpg"),
        ).assertOverview(productsCreatedCount = 1L).product(BATMAN_CAPES)
    }

    private fun seedAwesomeJeans(): Product {
        val jeansFields = mapOf(
            PRODUCT_NAME_ENGLISH to AWESOME_JEANS,
            STATUS_V2 to "Published",
            PRODUCT_TYPE to JEANS,
            PRODUCT_DESCRIPTION_ENGLISH to "Jeans [Complete Edition] + Full DLC Pack",
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 6,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
            OPTION_1_NAME to "Size",
            PRODUCT_IMAGES to "jeans-hero.jpg jeans-detail.jpg",
        )
        return submit(
            rows = listOf(
                jeansFields + mapOf(SKU to "SKU-S", OPTION_1_VALUE to "S", OPTION_IMAGE to "jeans-s.jpg"),
                jeansFields + mapOf(SKU to "SKU-M", OPTION_1_VALUE to "M"),
                jeansFields + mapOf(SKU to "SKU-L", OPTION_1_VALUE to "L", OPTION_STATUS to "Unpublished"),
            ),
            imageNames = listOf("jeans-hero.jpg", "jeans-detail.jpg", "jeans-s.jpg"),
        ).assertOverview(productsCreatedCount = 1L).product(AWESOME_JEANS)
    }

    private fun batmanCapesRow(product: Product): Map<ProductColumnIdentifier, Any> {
        return batmanCapesFields() + (PRODUCT_TOKEN to product.token!!)
    }

    private fun batmanCapesFields(): Map<ProductColumnIdentifier, Any> {
        return mapOf(
            PRODUCT_NAME_ENGLISH to BATMAN_CAPES,
            STATUS_V2 to "Published",
            SKU to "SKU-S",
            PRODUCT_TYPE to BLANKET,
            PRODUCT_DESCRIPTION_ENGLISH to "Batman Capes [Complete Edition] + Full DLC Pack",
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 6,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "S",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
        )
    }

    private fun awesomeJeansRow(product: Product, size: String): Map<ProductColumnIdentifier, Any> {
        return exportRows(product).single { it[OPTION_1_VALUE] == size }
    }

    private fun createProductWithTwoImages(name: String): Product {
        return submit(
            rows = listOf(twoImageProductFields(name) + (PRODUCT_IMAGES to "hero-image.png secondary-image.png")),
            imageNames = listOf("hero-image.png", "secondary-image.png"),
        ).product(name)
    }

    private fun twoImageProductRow(product: Product, productImages: String): Map<ProductColumnIdentifier, Any> {
        return twoImageProductFields(product.name!!) + mapOf(
            PRODUCT_TOKEN to product.token!!,
            PRODUCT_IMAGES to productImages,
        )
    }

    private fun twoImageProductFields(name: String): Map<ProductColumnIdentifier, Any> {
        return mapOf(
            PRODUCT_NAME_ENGLISH to name,
            STATUS_V2 to "Draft",
            PRODUCT_TYPE to BLANKET,
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 6,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )
    }

    private fun setStoredImageSequence(product: Product, sequence: Long) {
        transactor.callPrimary { session ->
            val image = storedProduct(session, product).images.single()
            image.sequence = sequence
            session.update(image)
        }
    }

    private fun markStoredImagesAsHero(product: Product) {
        transactor.callPrimary { session ->
            for (image in storedProduct(session, product).images) {
                image.setType(HERO)
                session.update(image)
            }
        }
    }

    private fun storedProduct(session: WriteSession, product: Product): DbCatalogProduct {
        return checkNotNull(
            ProductQueries.singleOrNullByTokenAndBrand(
                session = session,
                productToken = product.token!!.toToken(),
                brandToken = brandUser.getBrandToken(),
                includeDeleted = false,
            ),
        )
    }

    private fun assertSingleHeroImage(product: Product) {
        with(product.images) {
            assertThat(filter { it.type == HERO }).hasSize(1)
            assertThat(filter { it.type == PRODUCT }).hasSize(size - 1)
        }
    }

    private fun assertInventoryWarning(result: ImportRunResult) {
        assertThat(result.entityLogs.filter { it.status == ROW_WARNING }.map { it.englishStatusMessage })
            .contains(INVENTORY_WARNING)
    }

    private fun exportRows(product: Product): List<Map<ProductColumnIdentifier, String>> {
        return testBulkProductSheetCreator.exportProductRows(brandUser, listOf(product.token!!))
    }

    private fun submit(
        rows: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): ImportRunResult = bulkImportRunResults.submit(brandUser, rows, imageNames)

    private fun Product.optionWithSize(size: String): ProductOption {
        return options.single { option -> option.variations.any { it.value_ == size } }
    }

    private fun XSSFWorkbook.removeHeaderRows(productSheetName: String) {
        val productSheet = getSheet(productSheetName)
        productSheet.removeRow(productSheet.getRow(0))
        productSheet.removeRow(productSheet.getRow(1))
    }
}

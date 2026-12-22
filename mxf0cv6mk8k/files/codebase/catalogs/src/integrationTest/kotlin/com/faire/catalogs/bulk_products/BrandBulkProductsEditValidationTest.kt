package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEST_SELLER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val JEANS = "Jeans"
private const val SUPERMAN_CAPE = "Superman Cape"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsEditValidationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        listOf(BLANKET, JEANS).forEach { defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(it) }
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `best seller column is ignored`() {
        val product = seedProduct(
            name = "Batman Capes",
            options = listOf(option(PUBLISHED, variation("Size", "S"))),
            makerBestSeller = false,
        )
        val productValues = mapOf(
            PRODUCT_NAME_ENGLISH to "Dark Knight Capes",
            STATUS_V2 to "Draft",
            PRODUCT_TOKEN to product.token!!,
            PRODUCT_TYPE to BLANKET,
            PRODUCT_DESCRIPTION_ENGLISH to "Dark Knight [Complete Edition] + Full DLC Pack",
            CASE_QUANTITY to 8,
            MINIMUM_ORDER_QUANTITY to 90,
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "S",
            PRODUCT_IMAGES to "product-image-0.jpg",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
            BEST_SELLER to "Yes",
        )

        val result = submit(rows = listOf(productValues), imageNames = listOf("product-image-0.jpg"))

        with(result.product("Dark Knight Capes")) {
            assertThat(description).isEqualTo("Dark Knight [Complete Edition] + Full DLC Pack")
            assertThat(makerBestSeller).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `columns missing from the sheet leave the product unchanged`() {
        val product = seedProduct(name = "Awesome Jeans", options = listOf(option(PUBLISHED, variation("Size", "S"))))
        val productValues = mapOf(
            PRODUCT_NAME_ENGLISH to "Awesome Jeans",
            STATUS_V2 to "Draft",
            PRODUCT_TOKEN to product.token!!,
            PRODUCT_TYPE to JEANS,
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "S",
            PRODUCT_IMAGES to "product-image-0.jpg",
        )

        val result = submit(rows = listOf(productValues), imageNames = listOf("product-image-0.jpg"))

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.successActions("Awesome Jeans")).containsOnly(ENTITY_UPDATED)
        with(result.product("Awesome Jeans")) {
            assertThat(lifecycleState).isEqualTo(DRAFT)
            assertThat(taxonomyType?.name).isEqualTo(JEANS)
            assertThat(options.single().variations.single { it.name == "Size" }.value_).isEqualTo("S")
        }
    }

    @Test
    @RunJobs
    fun `product with no options can be unpublished`() {
        val product = seedProduct(name = SUPERMAN_CAPE, options = null)
        val productValues = mapOf(
            PRODUCT_NAME_ENGLISH to SUPERMAN_CAPE,
            PRODUCT_TOKEN to product.token!!,
            STATUS_V2 to "Unpublished",
            PRODUCT_TYPE to BLANKET,
        )

        val result = submit(listOf(productValues))

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.successActions(SUPERMAN_CAPE)).containsOnly(ENTITY_UPDATED)
        with(result.product(SUPERMAN_CAPE)) {
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(options).hasSize(1)
        }
    }

    @Test
    @RunJobs
    fun `unpublishing a product and deleting its only option gives an error`() {
        val product = seedProduct(name = SUPERMAN_CAPE, options = listOf(option(PUBLISHED, variation("Color", "Red"))))

        val result = submit(
            listOf(
                editRow(product, variation("Color", "Red")) +
                    mapOf(STATUS_V2 to "Unpublished", OPTION_STATUS to "Deleted"),
            ),
        )

        assertSingleProductError(
            result,
            "Your file deletes every option of this product. Keep at least one option. To remove the whole product, set Product Status " +
                "to “Deleted”.",
        )
    }

    @Test
    @RunJobs
    fun `changing a product option name gives an error`() {
        val product = seedProduct(name = SUPERMAN_CAPE, options = listOf(option(PUBLISHED, variation("Color", "Red"))))

        val result = submit(listOf(editRow(product, variation("Colour", "Red"))))

        assertSingleProductError(
            result,
            "You can’t rename option types (like Size or Color) on an existing product. Use the same option names as the product on " +
                "Faire, or create a new product.",
        )
    }

    @Test
    @RunJobs
    fun `adding or removing variations gives an error`() {
        val product = seedProduct(name = SUPERMAN_CAPE, options = listOf(option(PUBLISHED, variation("Color", "Red"))))

        val addedVariation = submit(
            listOf(editRow(product, variation("Color", "Red"), variation("Material", "Gold"))),
        )
        val removedVariation = submit(listOf(editRow(product)))

        assertSingleProductError(
            addedVariation,
            "You can’t add or remove option types (like Size or Color) on an existing product. Use the same option names as the product " +
                "on Faire, or create a new product.",
        )
        assertSingleProductError(
            removedVariation,
            "You can’t add or remove option types (like Size or Color) on an existing product. Use the same option names as the product " +
                "on Faire, or create a new product.",
        )
    }

    @Test
    @RunJobs
    fun `adding variations to a product that didn't have one gives an error`() {
        val product = seedProduct(name = SUPERMAN_CAPE, options = null)

        val result = submit(listOf(editRow(product, variation("Size", "L"))))

        assertSingleProductError(
            result,
            "You can’t add or remove option types (like Size or Color) on an existing product. Use the same option names as the product " +
                "on Faire, or create a new product.",
        )
    }

    @Test
    @RunJobs
    fun `switching variation columns gives an error`() {
        val product = seedProduct(
            name = SUPERMAN_CAPE,
            options = listOf(option(PUBLISHED, variation("Color", "Red"), variation("Size", "L"))),
        )

        val result = submit(listOf(editRow(product, variation("Size", "L"), variation("Color", "Red"))))

        assertSingleProductError(
            result,
            "You can’t change the order of option types on an existing product. Put Option 1 Name, Option 2 Name, and Option 3 Name " +
                "back in their original order.",
        )
    }

    @Test
    @RunJobs
    fun `unpublishing a product and deleting all of its options gives an error`() {
        val product = seedProduct(
            name = SUPERMAN_CAPE,
            options = listOf(
                option(PUBLISHED, variation("Color", "Red")),
                option(PUBLISHED, variation("Color", "Yellow")),
            ),
        )
        val deletedRow = mapOf(STATUS_V2 to "Unpublished", OPTION_STATUS to "Deleted")

        val result = submit(
            listOf(
                editRow(product, variation("Color", "Red")) + deletedRow,
                editRow(product, variation("Color", "Yellow")) + deletedRow,
            ),
        )

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.entityLogs)
            .isNotEmpty()
            .allSatisfy { log ->
                assertThat(log.status).isEqualTo(ERROR_INVALID_ROW)
                assertThat(log.statusMessage).isEqualTo(
                    "Your file deletes every option of this product. Keep at least one option. To remove the whole product, set Product " +
                        "Status to “Deleted”.",
                )
                assertThat(log.englishStatusMessage).isEqualTo(
                    "Your file deletes every option of this product. Keep at least one option. To remove the whole product, set Product " +
                        "Status to “Deleted”.",
                )
            }
    }

    @Test
    @RunJobs
    fun `options with deleted status are rejected when adding a product`() {
        val newProductValues = mapOf(
            STATUS_V2 to "Unpublished",
            PRODUCT_TYPE to BLANKET,
            PRODUCT_DESCRIPTION_ENGLISH to "Some Description",
            PRODUCT_IMAGES to "product-image-0.jpg",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
            OPTION_1_NAME to "Size",
            CASE_QUANTITY to "1",
            MINIMUM_ORDER_QUANTITY to "1",
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )

        val result = submit(
            rows = listOf(
                newProductValues +
                    mapOf(PRODUCT_NAME_ENGLISH to SUPERMAN_CAPE, OPTION_1_VALUE to "S", OPTION_STATUS to "Deleted"),
                newProductValues + mapOf(PRODUCT_NAME_ENGLISH to "Thor Cape", OPTION_1_VALUE to "M"),
                newProductValues +
                    mapOf(PRODUCT_NAME_ENGLISH to "Vision Cape", OPTION_1_VALUE to "S", STATUS_V2 to "Deleted"),
            ),
            imageNames = List(3) { "product-image-0.jpg" },
        )

        result.assertOverview(productsCreatedCount = 1L, productsWithErrorsCount = 2L)
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                SUPERMAN_CAPE to listOf(
                    "This option is marked “Deleted”, but it isn’t on Faire yet. To add it, change its Option Status. If you don’t want " +
                        "it, delete the row from your file.",
                ),
                "Vision Cape" to listOf(
                    "This product is marked “Deleted”, but it isn’t on Faire yet. To add it, change its Product Status. If you don’t " +
                        "want it, delete its rows from your file.",
                ),
            ),
        )
        with(result.product("Thor Cape")) {
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(options.single().variations.single().value_).isEqualTo("M")
        }
    }

    @Test
    @RunJobs
    fun `products with a restock date must be published`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val product = seedProduct(name = "Awesome Jeans", options = listOf(option(PUBLISHED, variation("Size", "S"))))
        val productValues = mapOf(
            PRODUCT_NAME_ENGLISH to "Awesome Jeans",
            PRODUCT_TOKEN to product.token!!,
            PRODUCT_TYPE to JEANS,
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "S",
            STATUS_V2 to "Unpublished",
            RESTOCK_DATE to "2020-02-10",
        )

        val result = submit(listOf(productValues))

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.entityLogs.filter { it.productToken == product.token }.map { it.englishStatusMessage })
            .isNotEmpty()
            .containsOnly("Restock dates only work for published products. Set Product Status to “Published”, or clear Restock Date.")
    }

    @Test
    @RunJobs
    fun `cannot edit products for another brand`() {
        val wrongBrandProduct = seedProduct(
            name = SUPERMAN_CAPE,
            options = listOf(option(DRAFT, variation("Size", "S"))),
        )
        val otherBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()

        val result = bulkImportRunResults.submit(
            otherBrandUser,
            listOf(editRow(wrongBrandProduct, variation("Size", "S")) + (STATUS_V2 to "Draft")),
        )

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName().values.flatten())
            .isNotEmpty()
            .containsOnly(
                "The token ${wrongBrandProduct.token} belongs to a product in another Faire shop. Check that you’re uploading to " +
                    "the right shop, or clear the token to create a new product.",
            )
    }

    @Test
    @RunJobs
    fun `draft product with blank option name and an inventory warning can be imported`() {
        val result = submit(
            listOf(
                mapOf(
                    PRODUCT_NAME_ENGLISH to "Brand New Product",
                    STATUS_V2 to "Draft",
                    PRODUCT_TYPE to JEANS,
                    OPTION_STATUS to "Published",
                    USD_PRICE_WHOLESALE to "$10.00",
                    USD_PRICE_RETAIL to "$19.99",
                    ON_HAND_INVENTORY_ORIGINAL to "12",
                    ON_HAND_INVENTORY to "16",
                    OPTION_1_NAME to "",
                    OPTION_1_VALUE to "Size",
                    OPTION_2_NAME to "Small",
                    OPTION_2_VALUE to "Material",
                ),
            ),
        )

        result.assertOverview(productsDraftCreatedCount = 1L, productsWithWarningsCount = 1L)
        assertThat(result.englishMessagesByProductName(ROW_WARNING).getValue("Brand New Product"))
            .contains("Inventory might have changed since the sheet was downloaded.")
    }

    @Test
    @RunJobs
    fun `sheet with an incorrect name gets an appropriate error message`() {
        val renamedSheet = testBulkProductSheetCreator.editWorkbook(englishSheetBytes()) { workbook ->
            workbook.setSheetName(workbook.getSheetIndex("Products"), "Products|Gibberish|Random")
        }

        val result = bulkImportRunResults.submitSpreadsheet(brandUser, renamedSheet)

        result.assertOverview(fileIsInvalid = true)
        assertThat(result.runLogs.single().englishStatusMessage).isEqualTo(
            "We couldn’t find the Products tab. Make sure you’re using the Faire template in English and that you didn’t " +
                "rename its tabs. Download a new template if you need to.",
        )
    }

    private fun seedProduct(
        name: String,
        options: List<ProductOption>?,
        makerBestSeller: Boolean? = null,
    ): Product {
        return productBuilderProvider.get()
            .setName(name)
            .setDescription("Some Description")
            .setTaxonomyType(BLANKET)
            .setLifecycleState(PUBLISHED)
            .setProductOptions(options)
            .setMakerBestSeller(makerBestSeller)
            .build(brandUser.brand)
    }

    private fun variation(name: String, value: String): ProductVariation = ProductVariation(name = name, value_ = value)

    private fun option(state: Product.LifecycleState, vararg variations: ProductVariation): ProductOption {
        return ProductOption(
            lifecycleState = state,
            variations = variations.toList(),
            wholesalePriceCents = 10_00L,
            retailPriceCents = 19_99L,
        )
    }

    private fun editRow(product: Product, vararg variations: ProductVariation): Map<ProductColumnIdentifier, Any> {
        val first = variations.getOrNull(0)
        val second = variations.getOrNull(1)
        return mapOf(
            PRODUCT_NAME_ENGLISH to product.name!!,
            PRODUCT_TOKEN to product.token!!,
            STATUS_V2 to "Published",
            PRODUCT_TYPE to BLANKET,
            OPTION_1_NAME to first?.name.orEmpty(),
            OPTION_1_VALUE to first?.value_.orEmpty(),
            OPTION_2_NAME to second?.name.orEmpty(),
            OPTION_2_VALUE to second?.value_.orEmpty(),
        )
    }

    private fun englishSheetBytes(): ByteArray {
        return testBulkProductSheetCreator.withBrandScope(brandUser.getBrandToken(), LocaleKey.ENGLISH) {
            testBulkProductSheetCreator.getProductSheetBytes(
                listOf(mapOf(PRODUCT_NAME_ENGLISH to "Cat Blanket", STATUS_V2 to "Draft", PRODUCT_TYPE to BLANKET)),
            )
        }
    }

    private fun submit(
        rows: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): ImportRunResult = bulkImportRunResults.submit(brandUser, rows, imageNames)

    private fun assertSingleProductError(result: ImportRunResult, englishMessage: String) {
        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName()).isEqualTo(mapOf(SUPERMAN_CAPE to listOf(englishMessage)))
    }
}

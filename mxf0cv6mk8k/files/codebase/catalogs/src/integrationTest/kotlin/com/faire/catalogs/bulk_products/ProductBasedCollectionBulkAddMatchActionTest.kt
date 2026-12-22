package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsColumnIdentifier
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddSheetBuilder
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddErrorsAction
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddMatchAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.proto.data.MatchProductBasedCollectionBulkAddRequest
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.IdentifierType.PRODUCT_NAME
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.IdentifierType.SKU
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError.ErrorType.MATCHED_MULTIPLE_PRODUCTS
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError.ErrorType.NO_MATCH
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.faire.webserver.ExtraMediaTypes
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Response
import misk.web.ResponseBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ERRORS_SHEET_INDEX = 1

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionBulkAddMatchActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var sheetBuilder: CollectionBulkAddSheetBuilder

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `rejects a user of another brand`() {
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            match(requestBrandToken = otherBrand.token.id, identifiers = listOf("MUG-1"))
        }.isSessionException()
    }

    @Test
    fun `returns not found when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117, false)

        assertThatThrownBy {
            match(identifiers = listOf("MUG-1"))
        }.isNotFound()
    }

    @Test
    fun `matches file rows by SKU, or by product name when the SKU is empty`() {
        val candle = productBuilderProvider.get()
            .setName("Lavender Candle")
            .addProductOption(listOf(ProductVariation("Size", "Small")), "LAV-S") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Size", "Large")), "LAV-L") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
        val mug = productBuilderProvider.get()
            .setName("Ceramic Mug")
            .setBrandCode("MUG-1")
            .build(brand)

        val response = match(
            file = workbook(
                templateRows = listOf(
                    listOf("SKU", "Product name", "Notes"),
                    listOf("LAV-S", "Lavender Candle"),
                    listOf("LAV-L"),
                    listOf("", " ceramic mug "),
                    listOf("MISSING-1", "Ceramic Mug"),
                    listOf("", "", "Blank row"),
                ),
            ),
        )

        assertThat(response.productsToAdd.map { it.product?.productToken to it.matchedIdentifiers })
            .containsExactly(candle.token to listOf("LAV-S", "LAV-L"), mug.token to listOf("ceramic mug"))
        assertThat(response.productsToAdd.map { it.rowCount }).containsExactly(2, 1)
        assertThat(response.rowErrors).containsExactly(
            RowError(identifier = "MISSING-1", identifierType = SKU, error = NO_MATCH, rowCount = 1),
        )
        assertThat(response.matchedRowCount).isEqualTo(3)
        assertThat(response.productsAlreadyInCollection).isEmpty()
        assertThat(response.collectionItemCount).isEqualTo(0)
    }

    @Test
    fun `stores an error file with a row for each file row that did not match exactly one product`() {
        productBuilderProvider.get().setName("Ceramic Mug").setBrandCode("MUG-1").build(brand)
        listOf("DUP-SKU-A", "DUP-SKU-B", "DUP-SKU-C").forEach { sku ->
            repeat(2) { index -> productBuilderProvider.get().setName("Tote $sku $index").setBrandCode(sku).build(brand) }
        }

        val response = match(
            file = workbook(
                templateRows = listOf(
                    listOf("SKU", "Product name"),
                    listOf("UNK-001"),
                    listOf("MUG-1"),
                    listOf("UNK-002"),
                    listOf("UNK-003"),
                    listOf("UNK-004", "Ceramic Mug"),
                    listOf("", "Linen Apron"),
                    listOf("DUP-SKU-A"),
                    listOf("DUP-SKU-B"),
                    listOf("DUP-SKU-C"),
                ),
            ),
        )

        val errorRows = brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
            .downloadBulkAddErrorFile(brand.token.id, response.errorFileId!!)
            .bytes()
            .sheetRows(ERRORS_SHEET_INDEX)
        assertThat(errorRows).containsExactly(
            listOf("SKU", "Product name", "Reason"),
            listOf("sku", "product_name", "reason"),
            listOf("UNK-001", "", "Not found"),
            listOf("UNK-002", "", "Not found"),
            listOf("UNK-003", "", "Not found"),
            listOf("UNK-004", "Ceramic Mug", "Not found"),
            listOf("", "Linen Apron", "Not found"),
            listOf("DUP-SKU-A", "", "Matched more than one product"),
            listOf("DUP-SKU-B", "", "Matched more than one product"),
            listOf("DUP-SKU-C", "", "Matched more than one product"),
        )
    }

    @Test
    fun `does not store an error file when every file row matches`() {
        productBuilderProvider.get().setName("Ceramic Mug").setBrandCode("MUG-1").build(brand)

        val response = match(
            file = workbook(templateRows = listOf(listOf("SKU", "Product name"), listOf("MUG-1"))),
        )

        assertThat(response.errorFileId).isNull()
    }

    @Test
    fun `stores an error file with pasted values in the column of their resolved identifier type`() {
        productBuilderProvider.get().setName("Ceramic Mug").setBrandCode("MUG-1").build(brand)
        productBuilderProvider.get().setName("Tote Bag").setBrandCode("TOTE-1").build(brand)
        productBuilderProvider.get().setName("Tote Bag").setBrandCode("TOTE-2").build(brand)

        val response = match(identifiers = listOf("NOPE", "MUG-1", "Tote Bag"))

        val errorRows = brandUser.action<ProductBasedCollectionBulkAddErrorsAction>()
            .downloadBulkAddErrorFile(brand.token.id, response.errorFileId!!)
            .bytes()
            .sheetRows(ERRORS_SHEET_INDEX)
        assertThat(errorRows).containsExactly(
            listOf("SKU", "Product name", "Reason"),
            listOf("sku", "product_name", "reason"),
            listOf("NOPE", "", "Not found"),
            listOf("", "Tote Bag", "Matched more than one product"),
        )
    }

    @Test
    fun `returns the collection item product of each matched product`() {
        productBuilderProvider.get()
            .setName("Lavender Candle")
            .addProductOption(listOf(ProductVariation("Size", "Small")), "LAV-S") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Size", "Large")), "LAV-L") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
        productBuilderProvider.get()
            .setName("Ceramic Mug")
            .setBrandCode("MUG-1")
            .build(brand)

        val response = match(identifiers = listOf("LAV-S", "MUG-1"))

        assertThat(
            response.productsToAdd.map { Triple(it.product?.name, it.product?.numberOfOptions, it.product?.brandCode) },
        ).containsExactly(Triple("Lavender Candle", 2L, null), Triple("Ceramic Mug", 1L, "MUG-1"))
    }

    @Test
    fun `does not match products that cannot be added to a collection`() {
        productBuilderProvider.get()
            .setName("Draft Candle")
            .setBrandCode("DRAFT-1")
            .setLifecycleState(DRAFT)
            .build(brand)
        productBuilderProvider.get()
            .setName("Unpublished Candle")
            .addProductOption(listOf(ProductVariation("Size", "Small")), "NFS-1") {
                lifecycleState(UNPUBLISHED)
                state(NOT_FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Size", "Large"))) {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
        val otherBrand = brandBuilderProvider.get().build()
        productBuilderProvider.get()
            .setName("Other Candle")
            .setBrandCode("OTHER-1")
            .build(otherBrand)

        val response = match(
            file = workbook(
                templateRows = listOf(
                    listOf("SKU", "Product name"),
                    listOf("DRAFT-1"),
                    listOf("NFS-1"),
                    listOf("OTHER-1"),
                    listOf("", "Draft Candle"),
                ),
            ),
        )

        assertThat(response.productsToAdd).isEmpty()
        assertThat(response.rowErrors).containsExactly(
            RowError(identifier = "DRAFT-1", identifierType = SKU, error = NO_MATCH, rowCount = 1),
            RowError(identifier = "NFS-1", identifierType = SKU, error = NO_MATCH, rowCount = 1),
            RowError(identifier = "OTHER-1", identifierType = SKU, error = NO_MATCH, rowCount = 1),
            RowError(identifier = "Draft Candle", identifierType = PRODUCT_NAME, error = NO_MATCH, rowCount = 1),
        )
    }

    @Test
    fun `reports a product name that matches multiple products`() {
        productBuilderProvider.get().setName("Tote Bag").setBrandCode("TOTE-1").build(brand)
        productBuilderProvider.get().setName("Tote Bag").setBrandCode("TOTE-2").build(brand)

        val response = match(
            file = workbook(
                templateRows = listOf(listOf("Product Name"), listOf("Tote Bag"), listOf("Tote Bag")),
                columnIdentifiers = listOf(CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME.value),
            ),
        )

        assertThat(response.productsToAdd).isEmpty()
        assertThat(response.rowErrors).containsExactly(
            RowError(
                identifier = "Tote Bag",
                identifierType = PRODUCT_NAME,
                error = MATCHED_MULTIPLE_PRODUCTS,
                matchedProductNames = listOf("Tote Bag", "Tote Bag"),
                rowCount = 2,
            ),
        )
        assertThat(response.matchedRowCount).isEqualTo(0)
    }

    @Test
    fun `matches a product name saved with surrounding spaces ignoring case`() {
        val mug = productBuilderProvider.get().setName("  Ceramic Mug ").setBrandCode("MUG-1").build(brand)

        val response = match(identifiers = listOf("CERAMIC MUG"))

        assertThat(response.productsToAdd.map { it.product?.productToken to it.matchedIdentifiers })
            .containsExactly(mug.token to listOf("CERAMIC MUG"))
    }

    @Test
    fun `matches pasted values by SKU or product name and splits out products already in the collection`() {
        val candle = productBuilderProvider.get()
            .setName("Lavender Candle")
            .setBrandCode("LAV-1")
            .build(brand)
        val mug = productBuilderProvider.get()
            .setName("Ceramic Mug")
            .setBrandCode("MUG-1")
            .build(brand)
        val collection = serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(mug.token!!.toToken()),
        )

        val response = match(
            collectionToken = collection.token.id,
            identifiers = listOf("MUG-1", " lavender candle ", "", "NOPE"),
        )

        assertThat(response.productsToAdd.map { it.product?.productToken to it.matchedIdentifiers })
            .containsExactly(candle.token to listOf("lavender candle"))
        assertThat(response.productsAlreadyInCollection.map { it.product?.productToken to it.matchedIdentifiers })
            .containsExactly(mug.token to listOf("MUG-1"))
        assertThat(response.rowErrors).containsExactly(
            RowError(identifier = "NOPE", identifierType = null, error = NO_MATCH, rowCount = 1),
        )
        assertThat(response.matchedRowCount).isEqualTo(2)
        assertThat(response.collectionItemCount).isEqualTo(1)
    }

    @Test
    fun `rejects a collection of another brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val collection = serviceEventFixture.createProductBasedCollection(brandToken = otherBrand.token)

        assertThatThrownBy {
            match(collectionToken = collection.token.id, identifiers = listOf("MUG-1"))
        }.isNotFound()
    }

    @Test
    fun `reads rows only from the template sheet named in the catalog language ignoring case`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = FRENCH)
        val frenchBrandUser = brandUserTesterFactory.signUp(frenchBrand)

        val response = match(
            user = frenchBrandUser,
            requestBrandToken = frenchBrand.token.id,
            file = workbook(
                productsRows = listOf(listOf("SKU", "Product name"), listOf("LAV-1", "Lavender Candle")),
                templateRows = listOf(listOf("SKU", "Product name"), listOf("MUG-1")),
                templateSheetName = sheetBuilder.templateSheetName(FRENCH).uppercase(),
            ),
        )

        assertThat(response.rowErrors.map { it.identifier }).containsExactly("MUG-1")
    }

    @Test
    fun `reads rows from the first sheet of a file without a template sheet`() {
        val response = match(
            file = workbook(
                productsRows = listOf(listOf("SKU"), listOf("LAV-1")),
                templateRows = listOf(listOf("product_name", "Item SKU"), listOf("", "MUG-1"), listOf("Lavender Candle")),
                columnIdentifiers = listOf(),
                templateSheetName = "Sheet1",
                templateSheetPosition = 0,
                instructionsSheet = false,
            ),
        )

        assertThat(response.rowErrors.map { it.identifier to it.identifierType })
            .containsExactly("MUG-1" to SKU, "Lavender Candle" to PRODUCT_NAME)
    }

    @Test
    fun `rejects a file with the instructions sheet and a renamed template sheet`() {
        assertThatThrownBy {
            match(file = workbook(templateRows = listOf(listOf("SKU"), listOf("MUG-1")), templateSheetName = "My products"))
        }.isBadRequest(
            "We couldn’t find the Template tab. Make sure you didn’t rename its tabs. Download a new template if you need to.",
        )
    }

    @Test
    fun `finds the columns by their identifiers whatever the header language`() {
        val candle = productBuilderProvider.get()
            .setName("Lavender Candle")
            .setBrandCode("LAV-1")
            .build(brand)
        val mug = productBuilderProvider.get()
            .setName("Ceramic Mug")
            .setBrandCode("MUG-1")
            .build(brand)

        val response = match(
            file = workbook(
                templateRows = listOf(
                    listOf("Produktname", "Artikelnummer"),
                    listOf("Lavender Candle", "MUG-1"),
                    listOf("Lavender Candle"),
                ),
                columnIdentifiers = listOf(
                    CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME.value,
                    CollectionBulkAddProductsColumnIdentifier.SKU.value,
                ),
            ),
        )

        assertThat(response.productsToAdd.map { it.product?.productToken to it.matchedIdentifiers })
            .containsExactly(mug.token to listOf("MUG-1"), candle.token to listOf("Lavender Candle"))
    }

    @Test
    fun `finds the columns by the SKU or product name headers in the first row without the identifier row`() {
        val response = match(
            file = workbook(
                templateRows = listOf(
                    listOf("Notes", " PRODUCT name ", "ARTIKELNUMMER"),
                    listOf("", "Lavender Candle", "MUG-1"),
                    listOf("", "Lavender Candle"),
                ),
                columnIdentifiers = listOf(),
            ),
        )

        assertThat(response.rowErrors.map { it.identifier to it.identifierType })
            .containsExactly("MUG-1" to SKU, "Lavender Candle" to PRODUCT_NAME)
    }

    @Test
    fun `finds the product name column by its header in another supported language`() {
        val response = match(
            file = workbook(
                templateRows = listOf(
                    listOf(
                        "Notes",
                        stringTranslator.get(FRENCH, "product_based_collections.bulk_add_products_export.columns.product_name_header"),
                    ),
                    listOf("", "Lavender Candle"),
                ),
                columnIdentifiers = listOf(),
            ),
        )

        assertThat(response.rowErrors.map { it.identifier to it.identifierType })
            .containsExactly("Lavender Candle" to PRODUCT_NAME)
    }

    @Test
    fun `rejects a file without a SKU or product name column`() {
        assertThatThrownBy {
            match(file = workbook(templateRows = listOf(listOf("Notes"), listOf("MUG-1")), columnIdentifiers = listOf()))
        }.isBadRequest(
            "The columns in your file don’t match our template. " +
                "Download our template, add your SKUs or product names, and upload it again.",
        )
    }

    @Test
    fun `rejects a template sheet without product rows`() {
        assertThatThrownBy {
            match(file = workbook(templateRows = listOf(listOf("SKU", "Product name"), listOf("", "", "Notes"))))
        }.isBadRequest("We couldn’t find any products in this file. Add your products to the Template tab, then upload again.")
    }

    @Test
    fun `rejects a file that is not xlsx`() {
        assertThatThrownBy {
            match(file = "SKU\nMUG-1".toByteArray(), fileContentType = "text/csv")
        }.isBadRequest("This file type isn’t supported. Save your file as an Excel workbook (.xlsx) and upload it again.")
    }

    @Test
    fun `rejects a params part over the size limit`() {
        settingsMutator.writeSingleValue(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES, 1024L * 1024)

        assertThatThrownBy {
            match(identifiers = listOf("A".repeat(1024 * 1024)))
        }.isBadRequest("Your file is too big. Use a file that is 1 MB or smaller.")
    }

    @Test
    fun `rejects more pasted values than the row limit`() {
        settingsMutator.writeSingleValue(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS, 1)

        assertThatThrownBy {
            match(identifiers = listOf("MUG-1", "LAV-1"))
        }.isBadRequest("You can add up to 1 rows at a time.")
    }

    private fun match(
        user: BrandUserTester = brandUser,
        requestBrandToken: String = brand.token.id,
        collectionToken: String? = null,
        identifiers: List<String> = listOf(),
        file: ByteArray? = null,
        fileContentType: String = ExtraMediaTypes.APPLICATION_SPREADSHEET,
    ): MatchProductBasedCollectionBulkAddResponse {
        val request = MatchProductBasedCollectionBulkAddRequest(
            productBasedCollectionToken = collectionToken,
            identifiers = identifiers,
        )
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .apply {
                if (file != null) {
                    addFormDataPart("file", "products.xlsx", file.toRequestBody(fileContentType.toMediaType()))
                }
            }
            .addFormDataPart("params", gson.toJson(request))
            .build()
        val buffer = Buffer()
        body.writeTo(buffer)
        return user.action<ProductBasedCollectionBulkAddMatchAction>()
            .matchBulkAddProducts(requestBrandToken, MultipartReader(buffer, body.boundary))
    }

    private fun workbook(
        templateRows: List<List<String>>,
        columnIdentifiers: List<String> = listOf(
            CollectionBulkAddProductsColumnIdentifier.SKU.value,
            CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME.value,
        ),
        productsRows: List<List<String>> = listOf(),
        templateSheetName: String = "Template",
        templateSheetPosition: Int = 2,
        instructionsSheet: Boolean = true,
    ): ByteArray {
        val templateRowsWithIdentifiers = if (columnIdentifiers.isEmpty()) {
            templateRows
        } else {
            templateRows.take(1) + listOf(columnIdentifiers) + templateRows.drop(1)
        }
        return XSSFWorkbook().use { workbook ->
            if (instructionsSheet) {
                workbook.createSheet("Instructions")
            }
            workbook.addSheet("Products", productsRows)
            workbook.addSheet(templateSheetName, templateRowsWithIdentifiers)
            workbook.setSheetOrder(templateSheetName, templateSheetPosition)
            val buffer = Buffer()
            workbook.write(buffer.outputStream())
            buffer.readByteArray()
        }
    }

    private fun Response<ResponseBody>.bytes(): ByteArray {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readByteArray()
    }

    private fun ByteArray.sheetRows(sheetIndex: Int): List<List<String>> =
        XSSFWorkbook(inputStream()).use { workbook ->
            val formatter = DataFormatter()
            workbook.getSheetAt(sheetIndex).map { row ->
                (0 until row.lastCellNum).map { formatter.formatCellValue(row.getCell(it)) }
            }
        }

    private fun XSSFWorkbook.addSheet(name: String, rows: List<List<String>>) {
        val sheet = createSheet(name)
        for ((rowIndex, values) in rows.withIndex()) {
            val row = sheet.createRow(rowIndex)
            for ((columnIndex, value) in values.withIndex()) {
                if (value.isNotEmpty()) row.createCell(columnIndex).setCellValue(value)
            }
        }
    }
}

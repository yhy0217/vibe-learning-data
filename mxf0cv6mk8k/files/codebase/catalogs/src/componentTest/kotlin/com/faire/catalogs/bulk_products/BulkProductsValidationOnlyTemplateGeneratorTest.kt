package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyColumnSetGeneratorV2
import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyTemplateGenerator
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.asHumanReadableShorthand
import com.faire.localization.CurrentUserEntity
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.TaxonomyType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.retailers.internal_service.ReducedTaxRate
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import com.google.inject.Key
import com.google.inject.Provider
import com.google.inject.TypeLiteral
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Optional

private const val INDEX_OF_FIRST_COLUMN_AFTER_IMAGES = 3

private object BulkProductsValidationOnlyTemplateGeneratorTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        val taxonomyLoader: BaseTaxonomyLoader = mockk(relaxed = true)
                        every { taxonomyLoader.getAllTypes() } returns listOf(TaxonomyType(name = "Apparel"))
                        bind<BaseTaxonomyLoader>().toInstance(taxonomyLoader)
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsValidationOnlyTemplateGeneratorTest {
    @MiskTestModule
    private val module = BulkProductsValidationOnlyTemplateGeneratorTestModule

    @Inject
    private lateinit var generator: BulkProductsValidationOnlyTemplateGenerator

    @Inject
    private lateinit var columnSetGeneratorV2: BulkProductsValidationOnlyColumnSetGeneratorV2

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var internalBrandTaxRatesServiceApi: FakeInternalBrandTaxRatesServiceApi

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val expectedSheetNames: List<String> by lazy {
        listOf(
            bulkUploaderLocalizedStrings.getProducts(),
            bulkUploaderLocalizedStrings.getInstructions(),
            bulkUploaderLocalizedStrings.getExamples(),
            bulkUploaderLocalizedStrings.getDataOptions(),
        )
    }

    @Test
    fun `default template has the expected sheets in the expected order`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token

        val workbook = generateTemplateAsBrand(brandToken).toXssfWorkbook()

        assertThat(workbook.numberOfSheets).isEqualTo(4)
        for ((idx, sheetName) in expectedSheetNames.withIndex()) {
            assertThat(workbook.getSheetAt(idx).sheetName).isEqualTo(sheetName)
        }
    }

    @Test
    fun `product name valid-values help text interpolates maxLength`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token

        val validValuesText = withBrandScope(sessionBrandToken = brandToken) {
            columnSetGeneratorV2.getColumnDefinitionSheetValues(PRODUCT_NAME, brandToken).validValuesText
        }

        assertThat(validValuesText)
            .isEqualTo("Any name of $NAME_MAX_LENGTH characters or fewer")
            .doesNotContain("{maxLength}")
    }

    @Test
    fun `expected header rows exist in the product sheet`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        // Optional or required
        with(productSheet.getRow(0)) {
            assertThat(getCell(0).stringCellValue).isEqualTo("Required")
            assertThat(getCell(1).stringCellValue).isEqualTo("Required")
            assertThat(getCell(2).stringCellValue).isEqualTo("Mandatory for at least one row for each product")
            assertThat(getCell(3).stringCellValue).isEqualTo("Required")
        }

        // Display Name
        with(productSheet.getRow(1)) {
            assertThat(getCell(0).stringCellValue).isEqualTo("Product Name")
            assertThat(getCell(1).stringCellValue).isEqualTo("Description")
            assertThat(getCell(2).stringCellValue).isEqualTo("Product Images")
            assertThat(getCell(3).stringCellValue).isEqualTo("Wholesale Price (USD)")
        }

        // Key
        with(productSheet.getRow(4)) {
            assertThat(getCell(0).stringCellValue).isEqualTo("info_product_name")
            assertThat(getCell(1).stringCellValue).isEqualTo("info_product_description")
            assertThat(getCell(2).stringCellValue).isEqualTo("product_images_for_validation")
            assertThat(getCell(3).stringCellValue).isEqualTo("price_wholesale")
        }
    }

    @Test
    fun `apparel-only attribute columns are never in the validation only sheet`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        val keys = productSheet.getRow(4).cellIterator().asSequence().map { it.stringCellValue }.toList()
        assertThat(keys).doesNotContain(
            FABRIC_CONTENT.value,
            CARE_INSTRUCTIONS.value,
            SEASON.value,
            PRIMARY_OCCASION.value,
            SECONDARY_OCCASION.value,
            PRIMARY_AESTHETIC.value,
            SECONDARY_AESTHETIC.value,
            PRIMARY_FIT.value,
            SECONDARY_FIT.value,
        )
    }

    @Test
    fun `customization group and custom lead time columns are never in the validation only sheet`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        val keys = productSheet.getRow(4).cellIterator().asSequence().map { it.stringCellValue }.toList()
        with(keys) {
            assertThat(this).doesNotContain(CUSTOM_LEAD_TIME.value)
            assertThat(this).doesNotContainAnyElementsOf(CustomizationGroupColumns.identifiersInSheetOrder.map { it.value })
        }
    }

    @Test
    fun `reduced vat column appears for a brand with reduced tax rates`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.GBR).build().token
        internalBrandTaxRatesServiceApi.setReducedRates(
            brandToken = brandToken,
            reducedRates = listOf(ReducedTaxRate.GBR_0_VAT, ReducedTaxRate.GBR_5_VAT),
        )

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        assertThat(productSheet.getRow(0).getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES).stringCellValue)
            .isEqualTo("Optional")
        assertThat(productSheet.getRow(1).getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES).stringCellValue)
            .isEqualTo("Reduced rate of VAT")
    }

    @Test
    fun `UK brand with GBP shop currency requires GBP wholesale and retail price`() {
        val brandToken = brandBuilderProvider.get()
            .setBasedIn(Country.GBR)
            .setShopCurrency(CurrencyUnit.GBP)
            .build()
            .token

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        with(productSheet.getRow(0)) {
            // GBP
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES).stringCellValue).isEqualTo("Required")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 1).stringCellValue).isEqualTo("Required")
            // USD
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 2).stringCellValue).isEqualTo("Optional")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 3).stringCellValue).isEqualTo("Optional")
        }

        with(productSheet.getRow(4)) {
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES).stringCellValue).isEqualTo("uk_price_wholesale")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 1).stringCellValue).isEqualTo("uk_price_retail")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 2).stringCellValue).isEqualTo("price_wholesale")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 3).stringCellValue).isEqualTo("price_retail")
        }
    }

    @Test
    fun `UK brand with USD shop currency requires USD wholesale and retail price`() {
        val brandToken = brandBuilderProvider.get()
            .setBasedIn(Country.GBR)
            .setShopCurrency(CurrencyUnit.USD)
            .build()
            .token

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        with(productSheet.getRow(0)) {
            // USD
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES).stringCellValue).isEqualTo("Required")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 1).stringCellValue).isEqualTo("Required")
            // CAD
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 2).stringCellValue).isEqualTo("Optional")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 3).stringCellValue).isEqualTo("Optional")
        }

        with(productSheet.getRow(4)) {
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES).stringCellValue).isEqualTo("uk_price_wholesale")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 1).stringCellValue).isEqualTo("uk_price_retail")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 2).stringCellValue).isEqualTo("price_wholesale")
            assertThat(getCell(INDEX_OF_FIRST_COLUMN_AFTER_IMAGES + 3).stringCellValue).isEqualTo("price_retail")
        }
    }

    @Test
    fun `selling method redesign columns exist in the product sheet with case size renamed`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        val redesignColumns = listOf(
            SELLING_METHOD,
            CASE_QUANTITY,
            MINIMUM_ORDER_QUANTITY,
            ITEM_WEIGHT,
            ITEM_WEIGHT_UNIT,
            ITEM_LENGTH,
            ITEM_WIDTH,
            ITEM_HEIGHT,
            ITEM_DIMENSIONS_UNIT,
            PACKAGED_WEIGHT,
            PACKAGED_WEIGHT_UNIT,
            PACKAGED_LENGTH,
            PACKAGED_WIDTH,
            PACKAGED_HEIGHT,
            PACKAGED_DIMENSIONS_UNIT,
        ).map { it.value }

        val productSheet = productSheetFor(generateTemplateAsBrand(brandToken))

        assertThat(productSheet.getRow(1).cellIterator().asSequence().map { it.stringCellValue }.toList())
            .doesNotContain("Case Quantity")
        assertThat(productSheet.getRow(1).cellIterator().asSequence().map { it.stringCellValue }.toList())
            .contains("Case Size")
        assertThat(productSheet.getRow(4).cellIterator().asSequence().map { it.stringCellValue }.toList())
            .containsSubsequence(redesignColumns)
    }

    @Test
    fun `packaged measurement columns are present in the product sheet`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        val packagedMeasurementColumnsInOrder = listOf(
            PACKAGED_WEIGHT,
            PACKAGED_WEIGHT_UNIT,
            PACKAGED_LENGTH,
            PACKAGED_WIDTH,
            PACKAGED_HEIGHT,
            PACKAGED_DIMENSIONS_UNIT,
        ).map { it.value }

        val headerNames = productSheetFor(generateTemplateAsBrand(brandToken))
            .getRow(4).cellIterator().asSequence().map { it.stringCellValue }.toList()

        assertThat(headerNames).containsSubsequence(packagedMeasurementColumnsInOrder)
    }

    @Test
    fun `data options sheet contains correct selling method and measurement unit options`() {
        val brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token

        val workbook = generateTemplateAsBrand(brandToken).toXssfWorkbook()
        val dataSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getDataOptions())

        assertThat(getDataOptionsForHeader(dataSheet, "Selling Method").take(4))
            .containsExactly("Selling Method", "By the case", "By the item", "Open sizing")

        assertThat(getDataOptionsForHeader(dataSheet, "Item Weight Unit").take(5))
            .containsExactly("Item Weight Unit", "lb", "oz", "kg", "g")

        assertThat(getDataOptionsForHeader(dataSheet, "Item Dimensions Unit").take(3))
            .containsExactly("Item Dimensions Unit", "in", "cm")

        assertThat(getDataOptionsForHeader(dataSheet, "Packaged Weight Unit").take(5))
            .containsExactly("Packaged Weight Unit", "lb", "oz", "kg", "g")

        assertThat(getDataOptionsForHeader(dataSheet, "Packaged Dimensions Unit").take(3))
            .containsExactly("Packaged Dimensions Unit", "in", "cm")
    }

    @Test
    fun `measurement unit dropdowns are ordered by the brand's country`() {
        val usaBrandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        val gbrBrandToken = brandBuilderProvider.get().setBasedIn(Country.GBR).build().token
        val nonExistentBrandToken = Token.generate<BRAND>()

        assertMeasurementUnitsDropdownOrder(
            generateTemplateAsBrand(usaBrandToken).toXssfWorkbook(),
            listOf(MassUnit.POUNDS, MassUnit.OUNCES, MassUnit.KILOGRAMS, MassUnit.GRAMS),
            listOf(DistanceUnit.INCHES, DistanceUnit.CENTIMETERS),
        )

        assertMeasurementUnitsDropdownOrder(
            generateTemplateAsBrand(gbrBrandToken).toXssfWorkbook(),
            listOf(MassUnit.KILOGRAMS, MassUnit.GRAMS, MassUnit.POUNDS, MassUnit.OUNCES),
            listOf(DistanceUnit.CENTIMETERS, DistanceUnit.INCHES),
        )

        // A request for a brand token that does not exist in the DB (e.g. an anonymous caller with a
        // stale or fabricated token) must fall back to the METRIC ordering rather than throw.
        assertMeasurementUnitsDropdownOrder(
            withBrandScope(sessionBrandToken = null) {
                generator.generateTemplate(nonExistentBrandToken)
            }.toXssfWorkbook(),
            listOf(MassUnit.KILOGRAMS, MassUnit.GRAMS, MassUnit.POUNDS, MassUnit.OUNCES),
            listOf(DistanceUnit.CENTIMETERS, DistanceUnit.INCHES),
        )
    }

    private fun assertMeasurementUnitsDropdownOrder(
        workbook: XSSFWorkbook,
        expectedWeightUnitsInOrder: List<MassUnit>,
        expectedDistanceUnitsInOrder: List<DistanceUnit>,
    ) {
        val dataSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getDataOptions())

        assertThat(getDataOptionsForHeader(dataSheet, "Item Weight Unit").take(5)).containsExactly(
            "Item Weight Unit",
            *expectedWeightUnitsInOrder.map { it.asHumanReadableShorthand() }.toTypedArray(),
        )
        assertThat(getDataOptionsForHeader(dataSheet, "Item Dimensions Unit").take(3)).containsExactly(
            "Item Dimensions Unit",
            *expectedDistanceUnitsInOrder.map { it.asHumanReadableShorthand() }.toTypedArray(),
        )
        assertThat(getDataOptionsForHeader(dataSheet, "Packaged Weight Unit").take(5)).containsExactly(
            "Packaged Weight Unit",
            *expectedWeightUnitsInOrder.map { it.asHumanReadableShorthand() }.toTypedArray(),
        )
        assertThat(getDataOptionsForHeader(dataSheet, "Packaged Dimensions Unit").take(3)).containsExactly(
            "Packaged Dimensions Unit",
            *expectedDistanceUnitsInOrder.map { it.asHumanReadableShorthand() }.toTypedArray(),
        )
    }

    private fun productSheetFor(sheets: List<WritableSheet>): XSSFSheet {
        val workbook = sheets.toXssfWorkbook()
        val productSheetName = bulkUploaderLocalizedStrings.getProducts()
        return workbook.getSheetAt(expectedSheetNames.indexOf(productSheetName))
    }

    private fun getDataOptionsForHeader(dataSheet: XSSFSheet, header: String): List<String> {
        val headers = dataSheet.getRow(0).cellIterator().asSequence().map { it.stringCellValue }.toList()
        return (0..dataSheet.lastRowNum).map {
            dataSheet.getRow(it).getCell(headers.indexOf(header)).stringCellValue
        }
    }

    private fun generateTemplateAsBrand(brandToken: Token<BRAND>): List<WritableSheet> {
        return withBrandScope(sessionBrandToken = brandToken) {
            generator.generateTemplate(brandToken)
        }
    }

    private fun <T> withBrandScope(sessionBrandToken: Token<BRAND>?, block: () -> T): T {
        val currentUserEntity = sessionBrandToken?.let { CurrentUserEntity.Brand(it) } ?: CurrentUserEntity.NoEntity
        return actionScoper.with(
            mapOf(
                Key.get(object : TypeLiteral<Optional<Token<BRAND>>>() {}) to Optional.ofNullable(sessionBrandToken),
                Key.get(object : TypeLiteral<Optional<CurrentUserEntity>>() {}) to Optional.of(currentUserEntity),
            ),
        ) {
            block()
        }
    }

    private fun List<WritableSheet>.toXssfWorkbook(): XSSFWorkbook {
        val outputStream = ByteArrayOutputStream()
        StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(this, outputStream)
        return XSSFWorkbook(ByteArrayInputStream(outputStream.toByteArray()))
    }
}

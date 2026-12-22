package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.brand.updateBrand
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_SHELF_LIFE_BULK_COLUMN_261021
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_REQUIRED
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_FIELD_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_OPTIONS_DELIMITER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HAS_CUSTOMIZATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WIDTH
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.DISPLAY_NAME_ROW_INDEX_V1
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.REQUIRED_OPTIONAL_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.ReservedColumnResolver
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.context.LocaleKeyContext
import com.faire.core.event.ServiceEventFixture
import com.faire.core.inject.ActionScoper
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.asHumanReadableShorthand
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.product.ProductOptionPriceConstraints
import com.faire.product.ProductVariationHelper
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.data.DefaultProductVariationMap
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.settings.CoreInternationalSettings
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.filters.ExportColumnFilters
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
import org.apache.poi.ss.usermodel.DataValidation.ErrorStyle
import org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType
import org.apache.poi.ss.usermodel.DataValidationConstraint.ValidationType
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFDataValidation
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Optional

private object BulkProductsExportGeneratorTemplateTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                StringTranslatorModule,
                object : KAbstractModule() {
                    override fun configure() {
                        // Only the specific taxonomy types asserted on below are seeded; the real taxonomy stack
                        // (DB-backed types, Redis caching) is not exercised by this generator's behavior under test.
                        val taxonomyLoader: BaseTaxonomyLoader = mockk(relaxed = true)
                        every { taxonomyLoader.getAllTypes() } returns listOf(
                            TaxonomyType(name = "Anklet"),
                            TaxonomyType(name = "Garden Gnome"),
                            TaxonomyType(name = "Sprinkles"),
                            TaxonomyType(name = "Suits - Women's"),
                        )
                        bind<BaseTaxonomyLoader>().toInstance(taxonomyLoader)
                        // Suggested option names (asserted on in the data options sheet) are the only caller of
                        // ProductVariationHelper exercised by this generator; its real implementation pulls in
                        // taxonomy-attribute/session lookups this test does not otherwise need.
                        val sizeEntry = DefaultProductVariationMap.Entry(
                            name = "Size",
                            type = ProductVariationType.SIZE,
                        )
                        val colorEntry = DefaultProductVariationMap.Entry(
                            name = "Color",
                            type = ProductVariationType.COLOR,
                        )
                        val defaultVariations = DefaultProductVariationMap(
                            listOf(
                                sizeEntry,
                                colorEntry,
                                DefaultProductVariationMap.Entry(name = "Occasion"),
                                DefaultProductVariationMap.Entry(name = "Aesthetic"),
                                DefaultProductVariationMap.Entry(name = "Fit"),
                                DefaultProductVariationMap.Entry(name = "Care Instructions"),
                                DefaultProductVariationMap.Entry(name = "Season"),
                                DefaultProductVariationMap.Entry(name = "Diet"),
                                DefaultProductVariationMap.Entry(name = "Production"),
                                DefaultProductVariationMap.Entry(name = "Storage"),
                                DefaultProductVariationMap.Entry(name = "Shelf life"),
                                DefaultProductVariationMap.Entry(name = "Allergens"),
                            ),
                        )
                        val productVariationHelper: ProductVariationHelper = mockk(relaxed = true)
                        every { productVariationHelper.getDefaultProductVariations(any()) } returns defaultVariations
                        every { productVariationHelper.getSizeDefaultProductVariation() } returns sizeEntry
                        every { productVariationHelper.getColorDefaultProductVariation() } returns colorEntry
                        bind<ProductVariationHelper>().toInstance(productVariationHelper)
                        val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider =
                            mockk(relaxed = true)
                        every { productVariationOptionNamesProvider.get() } returns ProductVariationOptionNames(
                            bulkUploaderMultipleOptionSuffix = "|Multiple",
                            bulkUploaderSizeOptionName = "Size",
                            bulkUploaderPrepackOptionName = "Size|Prepack",
                            bulkUploaderMultipleSizeOptionName = "Size|Multiple",
                            bulkUploaderPrepackMultiple = "Size|Prepack|Multiple",
                            bulkUploaderMultiplePrepack = "Size|Multiple|Prepack",
                            reservedOptionNames = setOf(),
                            sizeOptionNames = setOf("Size"),
                        )
                        bind<ProductVariationOptionNamesProvider>().toInstance(productVariationOptionNamesProvider)
                        // The retail-price description text (not asserted on by this test) is the only caller of
                        // this collaborator; its real implementation needs international configuration wiring
                        // this test does not otherwise need.
                        val productOptionPriceConstraints: ProductOptionPriceConstraints = mockk(relaxed = true)
                        every {
                            productOptionPriceConstraints.getMaxRetailPrice(any(), any())
                        } returns FaireMoney(amountCents = 0L, currency = CurrencyUnit.USD.code)
                        bind<ProductOptionPriceConstraints>().toInstance(productOptionPriceConstraints)
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsExportGeneratorTemplateTest {
    @MiskTestModule
    private val module = BulkProductsExportGeneratorTemplateTestModule

    @Inject
    private lateinit var generator: BulkProductsExportGenerator

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var taxonomyLoader: BaseTaxonomyLoader

    private lateinit var brandToken: Token<BRAND>

    private val expectedSheetNames: List<String> by lazy {
        listOf(
            bulkUploaderLocalizedStrings.getInstructions(),
            bulkUploaderLocalizedStrings.getProducts(),
            bulkUploaderLocalizedStrings.getDefinitions(),
            bulkUploaderLocalizedStrings.getDataOptions(),
        )
    }

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        settingsMutator.writeSingleValue(
            setting = CoreInternationalSettings.SUPPORTED_COUNTRIES,
            value = listOf("USA", "CAN", "GBR", "FRA", "DEU", "ITA", "ESP"),
        )
    }

    @Test
    fun `default template has the expected sheets in the expected order`() {
        val workbook = generateTemplate().toXssfWorkbook()

        assertThat(workbook.numberOfSheets).isEqualTo(expectedSheetNames.size)
        for ((idx, sheetName) in expectedSheetNames.withIndex()) {
            assertThat(workbook.getSheetAt(idx).sheetName).isEqualTo(sheetName)
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `standard template instruction row is recognized in every locale`(llmEnabled: Boolean) {
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, TemplateInstructionRowTestFixture.locales)
        settingsMutator.writeSingleValue(setting = ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, value = true)
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, llmEnabled)

        assertThat(TemplateInstructionRowTestFixture.locales).allSatisfy { locale ->
            generateTemplate(locale = locale).toXssfWorkbook().use { workbook ->
                TemplateInstructionRowTestFixture.assertRecognized(
                    workbook = workbook,
                    instructionRowIndex = REQUIRED_OPTIONAL_ROW_INDEX,
                    identifierRowIndex = IDENTIFIER_ROW_INDEX,
                    displayNameRowIndex = DISPLAY_NAME_ROW_INDEX_V1,
                    resolveReservedColumns = ReservedColumnResolver::reservedColumnIndices,
                    locale = locale,
                    llmEnabled = llmEnabled,
                )
            }
        }
    }

    @Test
    fun `instructions sheet has expected data`() {
        val instructionsSheet =
            generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getInstructions())

        assertThat(instructionsSheet.getRow(0).getCell(0).stringCellValue).isEqualTo("Faire Bulk Upload Instructions")
        assertThat(instructionsSheet.getRow(2).getCell(0).stringCellValue).startsWith("GENERAL INSTRUCTIONS")
        assertThat(instructionsSheet.getRow(4).getCell(0).stringCellValue).isEqualTo("RESOURCES")
        with(instructionsSheet.getRow(5).getCell(0)) {
            assertThat(stringCellValue)
                .isEqualTo("1. You can find examples for how to format your products in the Product Examples Sheet.")
            assertThat(hyperlink.address).startsWith("https://docs.google.com/spreadsheets/")
        }
        assertThat(instructionsSheet.getRow(8).getCell(0).stringCellValue)
            .contains("- Do not sort the sheet by any column")
        assertThat(instructionsSheet.getRow(8).heightInPoints).isGreaterThanOrEqualTo(100F)
        assertThat(instructionsSheet.getRow(9).heightInPoints).isLessThan(instructionsSheet.getRow(8).heightInPoints)
        with(instructionsSheet.getRow(22).getCell(0)) {
            assertThat(stringCellValue).isEqualTo("- Your product photos should comply with our Product Image guidelines.")
            assertThat(hyperlink.address).contains(SupportArticle.PRODUCT_IMAGE_GUIDELINES.id.toString())
        }
        assertThat(instructionsSheet.getRow(24).getCell(0).stringCellValue).isEqualTo("Questions? We are happy to help!")
        with(instructionsSheet.getRow(25).getCell(0)) {
            assertThat(stringCellValue).isEqualTo("Learn more about bulk uploads in the Help Center.")
            assertThat(hyperlink.address).contains(SupportArticle.BULK_UPLOADER.id.toString())
        }
        assertThat(instructionsSheet.getRow(26).getCell(0).stringCellValue).isEqualTo("Submit a request to our support team.")
        assertThat(instructionsSheet.lastRowNum).isEqualTo(26)
        assertThat(instructionsSheet).noneMatch { it.getCell(0)?.stringCellValue.orEmpty().startsWith("https://") }
    }

    @Test
    fun `instructions sheet explains the customization columns with a help center link`() {
        val instructionsSheet =
            generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getInstructions())

        val tipsRowIndex = instructionsSheet.indexOfFirst { it.isCustomProductTips() }
        assertThat(tipsRowIndex).isGreaterThan(0)
        with(instructionsSheet.getRow(tipsRowIndex).getCell(0).stringCellValue) {
            assertThat(this).startsWith("$CUSTOM_PRODUCT_TIPS_HEADING\n")
            assertThat(this).contains(
                "\"Customizable\"",
                "starting with \"Custom Field 1 Type\" and \"Custom Field 1 Name\"",
                "\"Custom Field 1 Options\"",
                "\"Custom Field 1 Character Limit\"",
                "\"Custom Lead Time\" is how long you need to fulfill the custom product.",
                "\"$CUSTOMIZATION_OPTIONS_DELIMITER\"",
                "Text input",
                "List of options",
                "File upload",
            )
        }
        with(instructionsSheet.getRow(tipsRowIndex + 1).getCell(0)) {
            assertThat(stringCellValue).isEqualTo(CUSTOM_PRODUCT_TIPS_LINK_TEXT)
            assertThat(hyperlink.address).contains(SupportArticle.CUSTOMIZABLE_PRODUCTS.id.toString())
        }
    }

    @Test
    fun `products sheet includes the customization and lead time columns in the expected order`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val identifiers = cellValues(productsSheet.getRow(IDENTIFIER_ROW_INDEX))
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))

        val columnOrder = listOf(
            USD_TESTER_PRICE,
            CONTINUE_SELLING_OUT_OF_STOCK,
            ON_HAND_INVENTORY,
            ON_HAND_INVENTORY_ORIGINAL,
            RESTOCK_DATE,
            TARIFF_CODE,
            HAS_CUSTOMIZATION,
            CUSTOMIZATION_INPUT_REQUIRED,
            CUSTOMIZATION_INSTRUCTIONS,
            CUSTOMIZATION_MOQ,
            USD_CUSTOMIZATION_CHARGE,
            CUSTOM_LEAD_TIME,
        ) + CustomizationGroupColumns.identifiersInSheetOrder

        with(identifiers) {
            assertThat(this).containsSubsequence(columnOrder.map { it.value })
            assertThat(this).doesNotContain(CUSTOMIZATION_INPUT_LIMIT.value)
        }
        val charLimitHeader = "Custom Field 1 Character Limit"
        assertThat(displayNames).containsSubsequence(
            "Customizable",
            "Custom Lead Time",
            "Custom Field 1 Type",
            "Custom Field 1 Name",
            "Custom Field 1 Options",
            charLimitHeader,
            "Custom Field 5 Character Limit",
        )
        val charLimitColumnIndex = displayNames.indexOf(charLimitHeader)
        assertThat(productsSheet.getColumnWidth(charLimitColumnIndex) / 256).isGreaterThanOrEqualTo(charLimitHeader.length)
    }

    @Test
    fun `products sheet warns on customization character limits outside the allowed whole number range`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))

        for (groupNumber in customizationGroupNumbers()) {
            val header = "Custom Field $groupNumber Character Limit"
            val validation = productsSheet.validationForColumn(displayNames.indexOf(header))
            with(validation.validationConstraint) {
                assertThat(validationType).isEqualTo(ValidationType.INTEGER)
                assertThat(operator).isEqualTo(OperatorType.BETWEEN)
                assertThat(formula1).isEqualTo("1")
                assertThat(formula2).isEqualTo(CUSTOMIZATION_CHAR_LIMIT_MAX.toString())
            }
            with(validation) {
                assertThat(errorStyle).isEqualTo(ErrorStyle.WARNING)
                assertThat(errorBoxTitle).isEqualTo(header)
                assertThat(errorBoxText)
                    .isEqualTo("Enter a whole number from 1 to $CUSTOMIZATION_CHAR_LIMIT_MAX in $header.")
                assertThat(regions.cellRangeAddresses.single().firstRow).isEqualTo(FIRST_PRODUCT_ROW_INDEX)
            }
        }
    }

    @Test
    fun `products sheet restricts customization types and custom lead time to the data options dropdowns`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))
        val dropdownHeaders = customizationGroupNumbers().map { "Custom Field $it Type" } + "Custom Lead Time"

        for (header in dropdownHeaders) {
            val validation = productsSheet.validationForColumn(displayNames.indexOf(header))
            with(validation.validationConstraint) {
                assertThat(validationType).isEqualTo(ValidationType.LIST)
                assertThat(formula1).startsWith("'${bulkUploaderLocalizedStrings.getDataOptions()}'!")
            }
            with(validation) {
                assertThat(errorStyle).isEqualTo(ErrorStyle.STOP)
                assertThat(regions.cellRangeAddresses.single().firstRow).isEqualTo(FIRST_PRODUCT_ROW_INDEX)
            }
        }
    }

    @Test
    fun `products sheet limits customization names to the maximum field name length and leaves options free text`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))

        for (groupNumber in customizationGroupNumbers()) {
            val nameValidation = productsSheet.validationForColumn(displayNames.indexOf("Custom Field $groupNumber Name"))
            with(nameValidation.validationConstraint) {
                assertThat(validationType).isEqualTo(ValidationType.TEXT_LENGTH)
                assertThat(operator).isEqualTo(OperatorType.LESS_OR_EQUAL)
                assertThat(formula1).isEqualTo(CUSTOMIZATION_FIELD_NAME_MAX_LENGTH.toString())
            }

            val optionsColumnIndex = displayNames.indexOf("Custom Field $groupNumber Options")
            assertThat(productsSheet.dataValidations).noneMatch { it.coversColumn(optionsColumnIndex) }
        }
    }

    @Test
    fun `data options sheet lists the custom lead time presets and customization types`() {
        val dataSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getDataOptions())

        assertThat(getDataOptionsForHeader(dataSheet, "Custom Lead Time").take(11)).containsExactly(
            "Custom Lead Time",
            "1 - 3 days",
            "4 - 7 days",
            "8 - 10 days",
            "11 - 14 days",
            "15 - 21 days",
            "22 - 30 days",
            "30 - 45 days",
            "46 - 60 days",
            "61 - 90 days",
            "90+ days",
        )
        assertThat(getDataOptionsForHeader(dataSheet, "Custom Field 1 Type").take(4))
            .containsExactly("Custom Field 1 Type", "Text input", "List of options", "File upload")
    }

    @Test
    fun `definitions sheet describes the custom lead time and customization group columns`() {
        val workbook = generateTemplate().toXssfWorkbook()
        val definitionsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getDefinitions())
        val productsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getProducts())

        with(definitionsSheet.single { it.getCell(0).stringCellValue == "Custom Lead Time" }) {
            assertThat(physicalNumberOfCells).isEqualTo(5)
            assertThat(getCell(1).stringCellValue)
                .isEqualTo("The lead time range for customized items. Leave blank to default to your shop lead time.")
            assertThat(getCell(2).stringCellValue).isEqualTo("See \"Data Options\" or dropdown")
            assertThat(getCell(3).stringCellValue).isEqualTo("Optional, defaults to shop lead time")
            assertThat(getCell(4).stringCellValue).isEqualTo("Must be the same across a product's options")
        }
        with(definitionsSheet.single { it.getCell(0).stringCellValue == "Custom Field 1 Name" }) {
            assertThat(physicalNumberOfCells).isEqualTo(5)
            assertThat(getCell(1).stringCellValue)
                .isEqualTo("The name or prompt for Custom Field 1 shown to retailers (e.g., \"Engraving Text\").")
            assertThat(getCell(2).stringCellValue).isEqualTo("Text of 70 characters or fewer")
            assertThat(getCell(3).stringCellValue)
                .isEqualTo("Mandatory for Custom Field 1. A customizable product needs at least one custom field")
        }
        with(definitionsSheet.single { it.getCell(0).stringCellValue == "Custom Field 1 Type" }) {
            assertThat(getCell(1).stringCellValue).isEqualTo(
                "The input type for Custom Field 1. Choose \"Text input\" for free-form text input, " +
                    "\"List of options\" for selectable options or \"File upload\" for a file the retailer uploads " +
                    "(png, jpg, pdf). Fill in Custom Field 1 Options only for \"List of options\" and " +
                    "Custom Field 1 Character Limit only for \"Text input\"; leave both blank for \"File upload\".",
            )
            assertThat(getCell(3).stringCellValue).isEqualTo("Optional, defaults to Text input when blank")
        }
        with(definitionsSheet.single { it.getCell(0).stringCellValue == "Customization Instructions" }) {
            assertThat(getCell(2).stringCellValue).isEqualTo("Instructions can be up to 200 characters long")
            assertThat(getCell(3).stringCellValue).isEqualTo("Optional")
        }
        assertThat(
            definitionsSheet.single { it.getCell(0).stringCellValue == "Customization Minimum Order Quantity" }.getCell(3).stringCellValue,
        ).isEqualTo("Optional, default to Minimum Order Quantity")
        assertThat(
            definitionsSheet.single { it.getCell(0).stringCellValue == "Custom Field 1 Character Limit" }.getCell(2).stringCellValue,
        ).isEqualTo("A positive number of 1000 or fewer")
        assertThat(definitionsSheet.single { it.getCell(0).stringCellValue == "Custom Field 2 Name" }.getCell(3).stringCellValue)
            .isEqualTo("Mandatory if anything else in Custom Field 2 is filled")
        with(definitionsSheet.single { it.getCell(0).stringCellValue == "Custom Field 1 Options" }) {
            assertThat(getCell(2).stringCellValue)
                .isEqualTo("Comma-separated list of up to 50 values, 100 characters or fewer each")
            assertThat(getCell(3).stringCellValue)
                .isEqualTo(
                    "Mandatory for List of options custom fields. Use a comma separated list and leave blank for other types",
                )
        }
        assertThat(definitionsSheet.map { it.getCell(0).stringCellValue })
            .doesNotContain("Customization Input Limit")

        val productHeaders = cellValues(productsSheet.getRow(0))
        val subheaders = cellValues(productsSheet.getRow(1))
        assertThat(subheaders[productHeaders.indexOf("Custom Lead Time")]).isEqualTo("Optional, defaults to shop lead time")
        assertThat(subheaders[productHeaders.indexOf("Custom Field 1 Type")]).isEqualTo("Optional, defaults to Text input when blank")
        assertThat(subheaders[productHeaders.indexOf("Custom Field 1 Character Limit")])
            .isEqualTo("Mandatory for Text input custom fields, defaults to 1000 when blank. Leave blank for other types")
    }

    @Test
    fun `products sheet colours every customization column header purple and no other column`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))
        val groupHeaders = customizationGroupNumbers().flatMap { groupNumber ->
            listOf("Type", "Name", "Options", "Character Limit").map { "Custom Field $groupNumber $it" }
        }
        val customizationHeaders = sharedCustomizationHeaders(displayNames) + "Custom Lead Time" + groupHeaders

        assertThat(displayNames).containsAll(customizationHeaders)
        assertThat(productsSheet.headersWithCustomizationColours(displayNames))
            .containsExactlyInAnyOrderElementsOf(customizationHeaders)
    }

    @Test
    fun `products sheet customization minimum order quantity formula accepts a blank case size`() {
        val workbook = generateTemplate().toXssfWorkbook()
        val productsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getProducts())
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))
        val validation = productsSheet.validationForColumn(displayNames.indexOf("Customization Minimum Order Quantity"))
        assertThat(validation.validationConstraint.validationType).isEqualTo(ValidationType.FORMULA)
        assertThat(validation.errorBoxText).isEqualTo(
            "Customization Minimum Order Quantity must be greater than or equal to Minimum Order Quantity and, " +
                "when Case Size is filled, a multiple of Case Size.",
        )
        val evaluate = { caseSize: Int?, moq: Int, customizationMoq: Int ->
            productsSheet.evaluateFormulaOnFirstProductRow(
                formula = validation.validationConstraint.formula1,
                cellValues = mapOf(
                    displayNames.indexOf("Case Size") to caseSize,
                    displayNames.indexOf("Minimum Order Quantity") to moq,
                    displayNames.indexOf("Customization Minimum Order Quantity") to customizationMoq,
                ),
            )
        }

        assertThat(evaluate(null, 6, 7)).isTrue()
        assertThat(evaluate(6, 6, 12)).isTrue()
        assertThat(evaluate(6, 6, 10)).isFalse()
        assertThat(evaluate(null, 8, 7)).isFalse()
    }

    @Test
    fun `apparel attribute columns are excluded from the default export template for a known brand`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val identifiers = cellValues(productsSheet.getRow(IDENTIFIER_ROW_INDEX))

        assertThat(identifiers).doesNotContainAnyElementsOf(
            listOf(
                FABRIC_CONTENT,
                CARE_INSTRUCTIONS,
                SEASON,
                PRIMARY_OCCASION,
                SECONDARY_OCCASION,
                PRIMARY_FIT,
                SECONDARY_FIT,
                PRIMARY_AESTHETIC,
                SECONDARY_AESTHETIC,
            ).map { it.value },
        )
    }

    @Test
    fun `products sheet excludes the shelf life column when the setting is off for the brand`() {
        mapShelfLifeColumnToAttribute()
        val foodBrandToken = brandWithPrimaryCategory(PrimaryCategory.FOOD_DRINK)
        settingsMutator.writeSingleValue(setting = ENABLE_SHELF_LIFE_BULK_COLUMN_261021, value = false)

        assertThat(productsSheetIdentifiers(foodBrandToken)).doesNotContain(SHELF_LIFE_V2.value)
    }

    @Test
    fun `products sheet excludes the shelf life column for a brand outside food and pets with no shelf life types`() {
        mapShelfLifeColumnToAttribute()
        val homeDecorBrandToken = brandWithPrimaryCategory(PrimaryCategory.HOME_DECOR)

        assertThat(productsSheetIdentifiers(homeDecorBrandToken)).doesNotContain(SHELF_LIFE_V2.value)
    }

    @Test
    fun `products sheet includes the shelf life column for a food and drink brand with no products`() {
        mapShelfLifeColumnToAttribute()
        val foodBrandToken = brandWithPrimaryCategory(PrimaryCategory.FOOD_DRINK)

        assertThat(productsSheetIdentifiers(foodBrandToken)).contains(SHELF_LIFE_V2.value)
    }

    @Test
    fun `products sheet includes the Faire managed on hand column only for Fulfilled by Faire brands`() {
        assertThat(productsSheetIdentifiers(brandToken)).doesNotContain(FAIRE_MANAGED_ON_HAND.value)

        val fbfBrandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        serviceEventFixture.updateBrand(fbfBrandToken) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_US)
        }
        assertThat(productsSheetIdentifiers(fbfBrandToken)).contains(FAIRE_MANAGED_ON_HAND.value)
    }

    private fun mapShelfLifeColumnToAttribute() {
        settingsMutator.writeSingleValue(
            setting = ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2,
            value = mapOf(SHELF_LIFE_V2.value to SHELF_LIFE_ATTRIBUTE_TOKEN),
        )
        every { taxonomyLoader.getProductAttributeValues(SHELF_LIFE_ATTRIBUTE_TOKEN) } returns
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = SHELF_LIFE_ATTRIBUTE_TOKEN.id,
                    name = SHELF_LIFE_ATTRIBUTE_NAME,
                    maxNumberOfValues = 1L,
                ),
                values = listOf(ProductTaxonomyAttributeValue(value_ = SHELF_LIFE_VALUE)),
            )
        every { taxonomyLoader.getAttributeAndValues(SHELF_LIFE_ATTRIBUTE_TOKEN) } returns TaxonomyAttributeAndValues(
            attribute = shelfLifeAttribute(),
            values = listOf(TaxonomyAttributeValue(value_ = SHELF_LIFE_VALUE)),
        )
    }

    private fun brandWithPrimaryCategory(primaryCategory: PrimaryCategory): Token<BRAND> {
        val token = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        serviceEventFixture.updateBrand(token) { event -> event.copy(primaryCategory = primaryCategory) }
        return token
    }

    private fun productsSheetIdentifiers(forBrandToken: Token<BRAND> = brandToken): List<String> {
        val productsSheet =
            generateTemplate(forBrandToken).toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        return cellValues(productsSheet.getRow(IDENTIFIER_ROW_INDEX))
    }

    @Test
    fun `template includes one name and description per language when English locales overlap`() {
        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, LocaleKey.ENGLISH, active = true)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, LocaleKey.ENGLISH_GB, active = true)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, LocaleKey.FRENCH, active = true)

        generateTemplate().toXssfWorkbook().use { workbook ->
            val sheet = workbook.getSheet(bulkUploaderLocalizedStrings.getProducts())
            val localizedIdentifiers = listOf(
                PRODUCT_NAME_ENGLISH.value,
                PRODUCT_NAME_FRENCH.value,
                PRODUCT_DESCRIPTION_ENGLISH.value,
                PRODUCT_DESCRIPTION_FRENCH.value,
            )
            assertThat(cellValues(sheet.getRow(IDENTIFIER_ROW_INDEX)).filter { it in localizedIdentifiers })
                .containsExactlyElementsOf(localizedIdentifiers)
            assertThat(cellValues(sheet.getRow(HEADER_ROW_INDEX)).filter { it.endsWith("(English)") })
                .containsExactly("Product Name (English)", "Description (English)")
        }
    }

    @Test
    fun `products sheet has exactly one Product Status column`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())

        assertThat(cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1)).filter { it == "Product Status" })
            .hasSize(1)
    }

    @Test
    fun `products sheet includes selling method columns in the expected order`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val identifiers = cellValues(productsSheet.getRow(IDENTIFIER_ROW_INDEX))
        val displayNames = cellValues(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1))

        val legacyMeasurementColumns = listOf(WEIGHT, LENGTH, WIDTH, HEIGHT)
        val columnOrder = listOf(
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
        )

        assertThat(displayNames).contains("Case Size")
        assertThat(identifiers).doesNotContain(MIN_ORDER_QUANTITY_TYPE.value)
        assertThat(identifiers).doesNotContainAnyElementsOf(legacyMeasurementColumns.map { it.value })
        assertThat(identifiers).containsSubsequence(columnOrder.map { it.value })
    }

    @Test
    fun `packaged measurement columns are present in the products sheet in the expected order`() {
        val productsSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getProducts())
        val identifiers = cellValues(productsSheet.getRow(IDENTIFIER_ROW_INDEX))

        val packagedMeasurementColumnsInOrder = listOf(
            PACKAGED_WEIGHT,
            PACKAGED_WEIGHT_UNIT,
            PACKAGED_LENGTH,
            PACKAGED_WIDTH,
            PACKAGED_HEIGHT,
            PACKAGED_DIMENSIONS_UNIT,
        )

        assertThat(identifiers).containsSubsequence(packagedMeasurementColumnsInOrder.map { it.value })
    }

    @Test
    fun `data options sheet has expected data`() {
        val dataSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getDataOptions())
        val headers = cellValues(dataSheet.getRow(0))

        assertThat(headers.toSet().size).`as`("Headers are distinct").isEqualTo(headers.size)

        assertThat(getDataOptionsForHeader(dataSheet, "Product Status")).contains(
            "Product Status",
            "Published",
            "Unpublished",
            "Deleted",
            "Draft",
        )

        assertThat(getDataOptionsForHeader(dataSheet, "Option Status")).contains(
            "Option Status",
            "Published",
            "Unpublished",
            "Deleted",
        )

        assertThat(getDataOptionsForHeader(dataSheet, "Product Type")).contains(
            "Product Type",
            "Anklet",
            "Garden Gnome",
            "Sprinkles",
            "Suits - Women's",
        )

        val countryColumn = getDataOptionsForHeader(dataSheet, "Made In Country")
        assertThat(countryColumn.subList(0, 10)).containsExactly(
            "Made In Country",
            "United States",
            "Canada",
            "United Kingdom",
            "France",
            "Germany",
            "Italy",
            "Spain",
            "Afghanistan",
            "Albania",
        )

        // OFAC countries are not listed as options
        assertThat(countryColumn).doesNotContain("North Korea", "Syria", "Iran", "Cuba")

        assertThat(countryColumn.subList(countryColumn.size - 3, countryColumn.size)).containsExactly(
            "Zambia",
            "Zimbabwe",
            "Åland Islands",
        )

        assertThat(getDataOptionsForHeader(dataSheet, "Preorder")).contains("Yes", "No")

        assertThat(getDataOptionsForHeader(dataSheet, "Suggested Option Names")).contains(
            "Occasion",
            "Aesthetic",
            "Fit",
            "Care Instructions",
            "Season",
            "Diet",
            "Production",
            "Storage",
            "Shelf life",
            "Allergens",
            "Size|Prepack",
            "Size|Multiple",
            "Color|Multiple",
        )
    }

    @Test
    fun `data options sheet contains correct selling method and measurement unit options`() {
        val dataSheet = generateTemplate().toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getDataOptions())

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
        assertMeasurementUnitsDropdownOrder(
            brandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token,
            expectedWeightUnitsInOrder = listOf(MassUnit.POUNDS, MassUnit.OUNCES, MassUnit.KILOGRAMS, MassUnit.GRAMS),
            expectedDistanceUnitsInOrder = listOf(DistanceUnit.INCHES, DistanceUnit.CENTIMETERS),
        )

        assertMeasurementUnitsDropdownOrder(
            brandToken = brandBuilderProvider.get().setBasedIn(Country.GBR).build().token,
            expectedWeightUnitsInOrder = listOf(MassUnit.KILOGRAMS, MassUnit.GRAMS, MassUnit.POUNDS, MassUnit.OUNCES),
            expectedDistanceUnitsInOrder = listOf(DistanceUnit.CENTIMETERS, DistanceUnit.INCHES),
        )
    }

    @Test
    fun `definitions sheet describes the GTIN column`() {
        val workbook = generateTemplate().toXssfWorkbook()
        val definitionsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getDefinitions())
        val productsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getProducts())

        assertThat(definitionsSheet).extracting<String> { it.getCell(0).stringCellValue }.contains("GTIN")
        with(definitionsSheet.single { it.getCell(0).stringCellValue == "GTIN" }) {
            assertThat(physicalNumberOfCells).isEqualTo(5)
            assertThat(getCell(1).stringCellValue)
                .isEqualTo("If you have a Global Trade Item Number to manage your inventory, enter it here.")
            assertThat(getCell(2).stringCellValue).isEqualTo("Only valid GS1 numbers")
            assertThat(getCell(3).stringCellValue).isEqualTo("Optional")
            assertThat(getCell(4).stringCellValue).isEqualTo("May differ across product options")
        }

        val productHeaders = cellValues(productsSheet.getRow(0))
        assertThat(productHeaders).contains("GTIN")
        val gtinColumnIndex = productHeaders.indexOf("GTIN")
        assertThat(productsSheet.getRow(1).getCell(gtinColumnIndex).stringCellValue).isEqualTo("Optional")
    }

    @Test
    fun `definitions sheet describes the Customization Input Required column`() {
        val workbook = generateTemplate().toXssfWorkbook()
        val definitionsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getDefinitions())
        val productsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getProducts())

        with(definitionsSheet.single { it.getCell(0).stringCellValue == "Customization Input Required" }) {
            assertThat(physicalNumberOfCells).isEqualTo(5)
            assertThat(getCell(1).stringCellValue)
                .isEqualTo("If your product requires customization instructions from the retailer, select \"Yes\".")
            assertThat(getCell(2).stringCellValue).isEqualTo("Yes / No")
            assertThat(getCell(3).stringCellValue).isEqualTo("Optional, default to No")
            assertThat(getCell(4).stringCellValue).isEqualTo("Must be the same across a product's options")
        }

        val productHeaders = cellValues(productsSheet.getRow(0))
        assertThat(productHeaders).contains("Customization Input Required")
        val columnIndex = productHeaders.indexOf("Customization Input Required")
        assertThat(productsSheet.getRow(1).getCell(columnIndex).stringCellValue)
            .isEqualTo("Optional, default to No")
    }

    @Test
    fun `continue selling column tells fulfilled by faire brands they fulfill orders themselves`() {
        val fbfBrandToken = brandBuilderProvider.get().setBasedIn(Country.USA).build().token
        serviceEventFixture.updateBrand(fbfBrandToken) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_US)
        }

        assertContinueSellingCopy(
            forBrandToken = fbfBrandToken,
            expectedHeader = "Continue selling when out of stock and fulfill yourself",
            expectedDescription = "Continue selling a product option when it\u2019s sold out and fulfill orders yourself. " +
                "Default to No if left blank.",
        )
    }

    @Test
    fun `continue selling column keeps the default copy for brands not fulfilled by faire`() {
        assertContinueSellingCopy(
            forBrandToken = brandToken,
            expectedHeader = "Continue selling when out of stock",
            expectedDescription = "When there is inventory for an option, whether or not to continue selling that " +
                "option when below the MOQ. Default to No if left blank",
        )
    }

    private fun assertContinueSellingCopy(
        forBrandToken: Token<BRAND>,
        expectedHeader: String,
        expectedDescription: String,
    ) {
        val workbook = generateTemplate(forBrandToken).toXssfWorkbook()
        val productsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getProducts())
        val definitionsSheet = workbook.getSheet(bulkUploaderLocalizedStrings.getDefinitions())

        val columnIndex = cellValues(productsSheet.getRow(IDENTIFIER_ROW_INDEX)).indexOf(CONTINUE_SELLING_OUT_OF_STOCK.value)
        assertThat(columnIndex).isNotNegative()
        assertThat(productsSheet.getRow(DISPLAY_NAME_ROW_INDEX_V1).getCell(columnIndex).stringCellValue)
            .isEqualTo(expectedHeader)
        assertThat(definitionsSheet.single { it.getCell(0).stringCellValue == expectedHeader }.getCell(1).stringCellValue)
            .isEqualTo(expectedDescription)
    }

    private fun assertMeasurementUnitsDropdownOrder(
        brandToken: Token<BRAND>,
        expectedWeightUnitsInOrder: List<MassUnit>,
        expectedDistanceUnitsInOrder: List<DistanceUnit>,
    ) {
        val dataSheet =
            generateTemplate(brandToken).toXssfWorkbook().getSheet(bulkUploaderLocalizedStrings.getDataOptions())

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

    private fun cellValues(row: Row): List<String> {
        return row.cellIterator().asSequence().map { it.stringCellValue }.toList()
    }

    private fun getDataOptionsForHeader(dataSheet: XSSFSheet, header: String): List<String> {
        val headers = cellValues(dataSheet.getRow(0))
        return (0..dataSheet.lastRowNum).map {
            dataSheet.getRow(it).getCell(headers.indexOf(header)).stringCellValue
        }
    }

    private fun generateTemplate(
        forBrandToken: Token<BRAND> = brandToken,
        locale: LocaleKey = LocaleKey.ENGLISH,
    ): List<WritableSheet> {
        return withBrandScope(forBrandToken, locale) {
            generator.generateWithoutProducts(
                forBrandToken,
                ExportColumnFilters(taxonomyTypes = null, brandToken = forBrandToken),
            )
        }
    }

    private fun <T> withBrandScope(brandToken: Token<BRAND>, locale: LocaleKey, block: () -> T): T {
        return actionScoper.with(
            mapOf(
                Key.get(object : TypeLiteral<Optional<Token<BRAND>>>() {}) to Optional.of(brandToken),
                Key.get(object : TypeLiteral<Optional<CurrentUserEntity>>() {}) to
                    Optional.of(CurrentUserEntity.Brand(brandToken)),
                Key.get(LocaleKeyContext::class.java) to LocaleKeyContext(locale),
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

private const val CUSTOM_PRODUCT_TIPS_HEADING = "CUSTOM PRODUCT TIPS"
private const val CUSTOM_PRODUCT_TIPS_LINK_TEXT = "- Learn more about custom products in the Help Center."
private const val FIRST_PRODUCT_ROW_INDEX = 3
private const val HEADER_ROW_INDEX = 0
private const val SUBHEADER_ROW_INDEX = 1
private const val CUSTOMIZATION_CHARGE_HEADER_PREFIX = "Customization Charge Per Unit"
private val CUSTOMIZATION_HEADER_RGB = XlsxColorEnum.DARK_PURPLE.rgb()
private val CUSTOMIZATION_SUBHEADER_RGB = XlsxColorEnum.PURPLE.rgb()

private fun XlsxColorEnum.rgb(): List<Int> =
    (color as XlsxColorType.RGBColor).color.let { listOf(it.red, it.green, it.blue) }

private const val SHELF_LIFE_ATTRIBUTE_NAME = "Shelf life"
private const val SHELF_LIFE_VALUE = "6 - 12 months"
private val SHELF_LIFE_ATTRIBUTE_TOKEN: Token<TAXONOMY_ATTRIBUTE> = "ta_shelflife".toToken()

private fun shelfLifeAttribute(): TaxonomyAttribute = TaxonomyAttribute(
    token = SHELF_LIFE_ATTRIBUTE_TOKEN.id,
    name = SHELF_LIFE_ATTRIBUTE_NAME,
    maxNumberOfValues = 1L,
)

private fun Row.isCustomProductTips(): Boolean =
    getCell(0)?.stringCellValue?.startsWith(CUSTOM_PRODUCT_TIPS_HEADING) == true

private fun sharedCustomizationHeaders(displayNames: List<String>): List<String> {
    val chargeHeaders = displayNames.filter { it.startsWith(CUSTOMIZATION_CHARGE_HEADER_PREFIX) }
    assertThat(chargeHeaders).isNotEmpty()
    return listOf(
        "Customizable",
        "Customization Instructions",
        "Customization Input Required",
        "Customization Minimum Order Quantity",
    ) + chargeHeaders
}

private fun XSSFSheet.headersWithCustomizationColours(displayNames: List<String>): List<String> {
    val headers = displayNames.filter { fillRgb(HEADER_ROW_INDEX, displayNames.indexOf(it)) == CUSTOMIZATION_HEADER_RGB }
    val subheaders =
        displayNames.filter { fillRgb(SUBHEADER_ROW_INDEX, displayNames.indexOf(it)) == CUSTOMIZATION_SUBHEADER_RGB }
    assertThat(subheaders).containsExactlyInAnyOrderElementsOf(headers)
    return headers
}

private fun XSSFSheet.fillRgb(rowIndex: Int, columnIndex: Int): List<Int>? {
    val color = getRow(rowIndex).getCell(columnIndex).cellStyle.fillForegroundColorColor as XSSFColor?
    return color?.rgb?.map { it.toInt() and 0xFF }
}

private fun XSSFSheet.evaluateFormulaOnFirstProductRow(formula: String, cellValues: Map<Int, Int?>): Boolean {
    val row = getRow(FIRST_PRODUCT_ROW_INDEX) ?: createRow(FIRST_PRODUCT_ROW_INDEX)
    for ((columnIndex, value) in cellValues) {
        val cell = row.getCell(columnIndex) ?: row.createCell(columnIndex)
        if (value == null) cell.setBlank() else cell.setCellValue(value.toDouble())
    }
    val formulaCell = row.createCell(row.lastCellNum.toInt())
    formulaCell.cellFormula = formula
    return workbook.creationHelper.createFormulaEvaluator().evaluate(formulaCell).booleanValue
}

private fun customizationGroupNumbers(): List<Int> =
    CustomizationGroupColumns.identifiers
        .mapNotNull { CustomizationGroupColumns.columnFor(it)?.groupNumber }
        .distinct()
        .sorted()

private fun XSSFSheet.validationForColumn(columnIndex: Int): XSSFDataValidation {
    assertThat(columnIndex).isNotNegative()
    return dataValidations.single { it.coversColumn(columnIndex) }
}

private fun XSSFDataValidation.coversColumn(columnIndex: Int): Boolean =
    regions.cellRangeAddresses.any { it.firstColumn <= columnIndex && columnIndex <= it.lastColumn }

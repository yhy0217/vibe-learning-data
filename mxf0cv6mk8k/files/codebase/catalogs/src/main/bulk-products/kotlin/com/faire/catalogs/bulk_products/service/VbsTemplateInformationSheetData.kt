package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.xlsx.cache.BorderStyleWrapper
import com.faire.xlsx.cache.XlsxBorderStyles
import com.faire.xlsx.cache.XlsxHorizontalAlignment
import com.faire.xlsx.cache.XlsxVerticalAlignment
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.WritableCell
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.colors.XlsxColorRGB
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.sheets.XlsxFormat
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private const val INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET = 1
private const val INSTRUCTION_V2_TEXT_COLUMN_OFFSET = 2
private const val INSTRUCTION_V2_BLANK_COLUMN_OFFSET = 3
private const val INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET = 4
private const val INSTRUCTION_V2_COLUMN_WIDTH = 59
private const val INSTRUCTION_V2_LEFT_BORDER_CELL_WIDTH = 3

private const val TITLE_FONT_SIZE = 24.0
private const val SUBTITLE_FONT_SIZE = 16.0

private val borderStyle = BorderStyleWrapper(
    borderStyle = XlsxBorderStyles.THIN,
    borderColor = XlsxColorEnum.INDEXED_BLACK.color,
)

private val smallTitleCellType = CellType.StylizedCell(
    typeTag = CellType.String,
    dataFormat = XlsxFormat.TEXT,
    hasTextWrapping = true,
    verticalAlignment = XlsxVerticalAlignment.TOP,
    isLocked = true,
    isBolded = true,
    fontHeight = SUBTITLE_FONT_SIZE,
)

@Singleton
internal class VbsTemplateInformationSheetData @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val clock: Clock,
) {
    private fun getBlankBorderCellType(
        hasTopBorder: Boolean = false,
        hasBottomBorder: Boolean = false,
        hasLeftBorder: Boolean = false,
        hasRightBorder: Boolean = false,
    ): CellType.StylizedCell =
        CellType.StylizedCell(
            typeTag = CellType.String,
            isLocked = false,
            dataFormat = XlsxFormat.TEXT,
            hasTextWrapping = true,
            verticalAlignment = XlsxVerticalAlignment.TOP,
            bottomBorder = if (hasBottomBorder) borderStyle else null,
            topBorder = if (hasTopBorder) borderStyle else null,
            leftBorder = if (hasLeftBorder) borderStyle else null,
            rightBorder = if (hasRightBorder) borderStyle else null,
        )

    fun getInstructionSheetV2(isPostActivation: Boolean = false): WritableSheet {
        val builder = WritableSheet.Builder()

        val instructionsColumnDefinition = ReadOnlyStringColumn<ProductOrOptionData>(
            columnIndex = INSTRUCTION_V2_TEXT_COLUMN_OFFSET,
            displayName = "", // Not used
            identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
            writeFunction = { null },
            width = INSTRUCTION_V2_COLUMN_WIDTH,
        )

        val blankColumnDefinitionBorderLeft = ReadOnlyStringColumn<ProductOrOptionData>(
            columnIndex = INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET,
            displayName = "", // Not used
            identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
            writeFunction = { null },
            width = INSTRUCTION_V2_LEFT_BORDER_CELL_WIDTH, // chosen because it looks reasonable
        )

        val blankColumnDefinitionBorderRight = ReadOnlyStringColumn<ProductOrOptionData>(
            columnIndex = INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET,
            displayName = "", // Not used
            identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
            writeFunction = { null },
        )

        val blankColumnDefinition = ReadOnlyStringColumn<ProductOrOptionData>(
            columnIndex = INSTRUCTION_V2_BLANK_COLUMN_OFFSET,
            displayName = "", // Not used
            identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
            writeFunction = { null },
        )

        val blankBottomBorderCellType = getBlankBorderCellType(hasBottomBorder = true)

        val blankTopCellType = getBlankBorderCellType(hasTopBorder = true)

        val subtitleCellType = CellType.StylizedCell(
            typeTag = CellType.String,
            isLocked = false,
            dataFormat = XlsxFormat.TEXT,
            hasTextWrapping = true,
            verticalAlignment = XlsxVerticalAlignment.TOP,
            isBolded = true,
        )

        val bottomBorders = listOf(
            WritableCell(
                columnIndex = INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET,
                type = getBlankBorderCellType(hasBottomBorder = true, hasLeftBorder = true),
                value = null,
            ),
            WritableCell(
                columnIndex = INSTRUCTION_V2_TEXT_COLUMN_OFFSET,
                type = blankBottomBorderCellType,
                value = null,
            ),
            WritableCell(
                columnIndex = INSTRUCTION_V2_BLANK_COLUMN_OFFSET,
                type = blankBottomBorderCellType,
                value = null,
            ),
            WritableCell(
                columnIndex = INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET,
                type = getBlankBorderCellType(hasBottomBorder = true, hasRightBorder = true),
                value = null,
            ),
        )

        return builder
            .addAllCellsAsRow(
                listOf(
                    INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET,
                    INSTRUCTION_V2_TEXT_COLUMN_OFFSET,
                    INSTRUCTION_V2_BLANK_COLUMN_OFFSET,
                    INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET,
                ).map { WritableCell(it, CellType.String, null) },
            )
            .addAllCellsAsRow(
                listOf(
                    WritableCell(
                        columnIndex = INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET,
                        type = getBlankBorderCellType(hasTopBorder = true, hasLeftBorder = true),
                        value = null,
                    ),
                    WritableCell(
                        columnIndex = INSTRUCTION_V2_TEXT_COLUMN_OFFSET,
                        type = blankTopCellType,
                        value = null,
                    ),
                    WritableCell(
                        columnIndex = INSTRUCTION_V2_BLANK_COLUMN_OFFSET,
                        type = blankTopCellType,
                        value = null,
                    ),
                    WritableCell(
                        columnIndex = INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET,
                        type = getBlankBorderCellType(hasTopBorder = true, hasRightBorder = true),
                        value = null,
                    ),
                ),
            )
            .addInstructionV2TextsBody(
                INSTRUCTION_V2_TEXT_COLUMN_OFFSET,
                INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET,
                INSTRUCTION_V2_BLANK_COLUMN_OFFSET,
                INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET,
                Pair(
                    stringTranslator.get(
                        if (!isPostActivation) {
                            "xlsx_bulk_uploader.sheets.instructions"
                        } else {
                            "xlsx_bulk_uploader.instructions.title_v2"
                        },
                    ),
                    CellType.StylizedCell(
                        typeTag = CellType.String,
                        dataFormat = XlsxFormat.TEXT,
                        hasTextWrapping = true,
                        verticalAlignment = XlsxVerticalAlignment.TOP,
                        isLocked = true,
                        isBolded = true,
                        fontHeight = TITLE_FONT_SIZE,
                    ),
                ),
                Pair("", CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.general_v2_part_1"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.general_v2_part_2"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.general_v2_part_3"), CellType.String),
                Pair("", CellType.String),
            )
            .addAllCellsAsRow(bottomBorders)
            .addInstructionV2TextsBody(
                INSTRUCTION_V2_TEXT_COLUMN_OFFSET,
                INSTRUCTION_V2_BORDER_LEFT_COLUMN_OFFSET,
                INSTRUCTION_V2_BLANK_COLUMN_OFFSET,
                INSTRUCTION_V2_BORDER_RIGHT_COLUMN_OFFSET,
                Pair("", CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.image_upload_title"), smallTitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.image_upload_subtitle"), subtitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.image_upload_part_1"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.image_upload_part_2"), CellType.String),
                Pair("", CellType.String),
                Pair("", CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_options_title"), smallTitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_options_subtitle"), subtitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_options_part_1"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_options_part_2"), CellType.String),
                Pair("", CellType.String),
                Pair("", CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_pre_packs_title"), smallTitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_pre_packs_part_1"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.list_pre_packs_part_2"), CellType.String),
                Pair("", CellType.String),
                Pair("", CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.avoid_errors_title"), smallTitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.avoid_errors_part_1"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.avoid_errors_part_2"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.avoid_errors_part_3"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.avoid_errors_part_4"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.avoid_errors_part_5"), CellType.String),
                Pair("", CellType.String),
                Pair("", CellType.String),
                *getAttributeInstructionsIfPostActivation(isPostActivation),
            )
            .addAllCellsAsRow(bottomBorders)
            .buildSheet(
                name = if (!isPostActivation) {
                    bulkUploaderLocalizedStrings.getInstructions()
                } else {
                    bulkUploaderLocalizedStrings.getTips()
                },
                configuration = SheetConfiguration(
                    numHeaderRows = 0,
                    columnDefinitions = listOf(
                        blankColumnDefinitionBorderLeft,
                        instructionsColumnDefinition,
                        blankColumnDefinition,
                        blankColumnDefinitionBorderRight,
                    ),
                    makeAllStringCellsReadOnly = true,
                    allowColumnHeaderColorOverrides = false,
                    shouldDisplayGridlines = false,
                ),
            )
    }

    private fun getAttributeInstructionsIfPostActivation(isPostActivation: Boolean): Array<Pair<String, CellType>> {
        return if (isPostActivation) {
            arrayOf(
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.attributes.title"), smallTitleCellType),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.attributes.part_1"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.attributes.part_2"), CellType.String),
                Pair(stringTranslator.get("xlsx_bulk_uploader.instructions.attributes.part_3"), CellType.String),
                Pair("", CellType.String),
                Pair("", CellType.String),
                Pair("", CellType.String),
            )
        } else {
            arrayOf(Pair("", CellType.String))
        }
    }

    private fun getDataHeaderPair(
        rowIndex: Int,
        productIndex: Int,
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
    ): List<WritableRow> {
        // Custom indexing starting from column 1
        val productHeader = WritableRow(
            rowNumber = rowIndex,
            cells = columnDefinitions.mapIndexed { index, value ->
                WritableCell(
                    columnIndex = index + 1,
                    type = CellType.StylizedCell(
                        typeTag = CellType.String,
                        isLocked = true,
                        topBorder = borderStyle,
                        bottomBorder = borderStyle,
                        leftBorder = borderStyle,
                        rightBorder = borderStyle,
                        foregroundColor = XlsxColorType.RGBColor(XlsxColorRGB(240, 240, 240)),
                        hasFillPattern = true,
                        verticalAlignment = XlsxVerticalAlignment.CENTER,
                        isBolded = true,
                    ),
                    value = value.writeHeader().value,
                )
            },
        )

        val product = sampleProducts[productIndex].second.mapIndexed { index, product ->
            WritableRow(
                rowNumber = rowIndex + 1 + index,
                cells = columnDefinitions.mapIndexed { cellIndex, value ->
                    value.write(product).addSurroundingBorders(cellIndex)
                },
            )
        }

        return listOf(productHeader) + product
    }

    fun getExampleSheet(columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>): WritableSheet {
        val dataHeaderPairs = sampleProducts.mapIndexed { index, sampleProduct ->
            getDataHeaderPair(sampleProduct.first, index, columnDefinitions)
        }
        val dataRows: List<WritableRow> = dataHeaderPairs.flatten()

        val widthColumnDefinitions = columnDefinitions.map { columnDefinition ->
            // description has a wider width
            if (columnDefinition.identifier == ProductColumnIdentifier.PRODUCT_DESCRIPTION) {
                ReadOnlyStringColumn<ProductOrOptionData>(
                    columnIndex = columnDefinition.columnIndex + 1,
                    displayName = "", // Not used
                    identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
                    writeFunction = { null },
                    width = 50,
                    isHidden = columnDefinition.isHidden,
                )
            } else {
                ReadOnlyStringColumn(
                    columnIndex = columnDefinition.columnIndex + 1,
                    displayName = "", // Not used
                    identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
                    writeFunction = { null },
                    width = 22,
                    isHidden = columnDefinition.isHidden,
                )
            }
        }

        return WritableSheet(
            name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.sheet_name"),
            rows = (dataRows + titleRows).sortedBy { it.rowNumber },
            configuration = SheetConfiguration(
                numHeaderRows = 0,
                columnDefinitions = widthColumnDefinitions,
                makeAllStringCellsReadOnly = true,
                lockSheet = true,
                shouldDisplayGridlines = false,
            ),
        )
    }

    private fun getExampleDateRelativeToNow(offsetInDays: Int): DateTime = clock.currentDateTime().plusDays(offsetInDays)

    private val sampleProducts: List<Pair<Int, List<ProductOrOptionData>>>
        get() {
            return listOf(
                6 to listOf(
                    ProductOrOptionData(
                        name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_1_name"),
                        status = ProductOrOptionStatus.PUBLISHED,
                        description = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_1_description"),
                        productImages = listOf("ParkLife01.JPG", "ParkLife02.JPG", "ParkLife03.JPG", "ParkLife04.JPG"),
                        wholesalePrice = moneyOf(15.0, CurrencyUnit.USD),
                        retailPrice = moneyOf(30.0, CurrencyUnit.USD),
                        canadianWholesalePrice = moneyOf(15.0, CurrencyUnit.CAD),
                        canadianRetailPrice = moneyOf(30.0, CurrencyUnit.CAD),
                        ukWholesalePrice = moneyOf(15.0, CurrencyUnit.GBP),
                        ukRetailPrice = moneyOf(30.0, CurrencyUnit.GBP),
                        euWholesalePrice = moneyOf(15.0, CurrencyUnit.EUR),
                        euRetailPrice = moneyOf(30.0, CurrencyUnit.EUR),
                        caseQuantity = 6,
                        minOrderQuantity = 6,
                        minOrderQuantityType = MinOrderQuantityType.CASE_PACK,
                        sku = "19283821",
                        productType = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_1_product_type"),
                    ),
                ),
                13 to listOf(
                    ProductOrOptionData(
                        name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.product_name"),
                        status = ProductOrOptionStatus.PUBLISHED,
                        description = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_description"),
                        productImages = listOf(
                            "https://cdn.shopify.com/s/files/1/0858/0080/products/smootherlegging-dove-1_720x.jpg?v=1609868" +
                                "294",
                        ),
                        wholesalePrice = moneyOf(75.0, CurrencyUnit.USD),
                        retailPrice = moneyOf(150.0, CurrencyUnit.USD),
                        canadianWholesalePrice = moneyOf(75.0, CurrencyUnit.CAD),
                        canadianRetailPrice = moneyOf(150.0, CurrencyUnit.CAD),
                        ukWholesalePrice = moneyOf(75.0, CurrencyUnit.GBP),
                        ukRetailPrice = moneyOf(150.0, CurrencyUnit.GBP),
                        euWholesalePrice = moneyOf(75.0, CurrencyUnit.EUR),
                        euRetailPrice = moneyOf(150.0, CurrencyUnit.EUR),
                        minOrderQuantity = 6,
                        minOrderQuantityType = MinOrderQuantityType.OPEN_PACK,
                        option1Name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_type_2"),
                        option1Value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_2"),
                        option2Name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_type_1"),
                        option2Value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_options"),
                        productType = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_product_type"),
                        madeInCountry = Country.USA,
                        fabricContent = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_fabric_content"),
                        attributes = mutableMapOf(
                            CARE_INSTRUCTIONS to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get(
                                            "xlsx_bulk_uploader.vbs_v2.example.product_2_care_instructions",
                                        ),
                                    ),
                                ),
                            ),
                            SEASON to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_season"),
                                    ),
                                ),
                            ),
                            PRIMARY_OCCASION to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.occasion"),
                                    ),
                                ),
                            ),
                            SECONDARY_OCCASION to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get(
                                            "xlsx_bulk_uploader.vbs_v2.headers.example.secondary_occasion",
                                        ),
                                    ),
                                ),
                            ),
                            PRIMARY_AESTHETIC to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get(
                                            "xlsx_bulk_uploader.vbs_v2.headers.example.secondary_aesthetic",
                                        ),
                                    ),
                                ),
                            ),
                            PRIMARY_FIT to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.fit"),
                                    ),
                                ),
                            ),
                        ),
                        preorderable = true,
                        shipByStartDate = getExampleDateRelativeToNow(7),
                        shipByEndDate = getExampleDateRelativeToNow(14),
                    ),
                ),
                20 to listOf(
                    ProductOrOptionData(
                        name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_name"),
                        status = ProductOrOptionStatus.PUBLISHED,
                        description = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_description"),
                        productImages = listOf(
                            "SKU1111111-01.JPG",
                            "SKU1111111-02.JPG",
                            "SKU1111111-03.JPG",
                            "SKU1111111-04.JPG",
                        ),
                        wholesalePrice = moneyOf(100.0, CurrencyUnit.USD),
                        retailPrice = moneyOf(200.0, CurrencyUnit.USD),
                        canadianWholesalePrice = moneyOf(100.0, CurrencyUnit.CAD),
                        canadianRetailPrice = moneyOf(200.0, CurrencyUnit.CAD),
                        ukWholesalePrice = moneyOf(100.0, CurrencyUnit.GBP),
                        ukRetailPrice = moneyOf(200.0, CurrencyUnit.GBP),
                        euWholesalePrice = moneyOf(100.0, CurrencyUnit.EUR),
                        euRetailPrice = moneyOf(200.0, CurrencyUnit.EUR),
                        caseQuantity = 4,
                        minOrderQuantity = 4,
                        minOrderQuantityType = MinOrderQuantityType.CASE_PACK,
                        option1Name = stringTranslator.get("product.default_variation.material.name"),
                        option1Value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_options_1"),
                        sku = "1111111",
                        productType = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_product_type"),
                    ),
                    ProductOrOptionData(
                        name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_name"),
                        status = ProductOrOptionStatus.PUBLISHED,
                        description = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_description"),
                        productImages = listOf(
                            "SKU22222-01.JPG",
                            "SKU22222-02.JPG",
                            "SKU22222-03.JPG",
                            "SKU22222-04.JPG",
                        ),
                        wholesalePrice = moneyOf(80.0, CurrencyUnit.USD),
                        retailPrice = moneyOf(160.0, CurrencyUnit.USD),
                        canadianWholesalePrice = moneyOf(80.0, CurrencyUnit.CAD),
                        canadianRetailPrice = moneyOf(160.0, CurrencyUnit.CAD),
                        ukWholesalePrice = moneyOf(80.0, CurrencyUnit.GBP),
                        ukRetailPrice = moneyOf(160.0, CurrencyUnit.GBP),
                        euWholesalePrice = moneyOf(80.0, CurrencyUnit.EUR),
                        euRetailPrice = moneyOf(160.0, CurrencyUnit.EUR),
                        caseQuantity = 4,
                        minOrderQuantity = 4,
                        minOrderQuantityType = MinOrderQuantityType.CASE_PACK,
                        option1Name = stringTranslator.get("product.default_variation.material.name"),
                        option1Value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_options_2"),
                        sku = "22222",
                        productType = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_3_product_type"),
                    ),
                ),
                28 to listOf(
                    ProductOrOptionData(
                        name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_4_name"),
                        status = ProductOrOptionStatus.PUBLISHED,
                        description = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_4_description"),
                        productImages = listOf(
                            "WAYHIGHBAGGY01.JPG",
                            "WAYHIGHBAGGY02.JPG",
                            "WAYHIGHBAGGY03.JPG",
                            "WAYHIGHBAGGY04.JPG",
                        ),
                        wholesalePrice = moneyOf(75.0, CurrencyUnit.USD),
                        retailPrice = moneyOf(150.0, CurrencyUnit.USD),
                        canadianWholesalePrice = moneyOf(75.0, CurrencyUnit.CAD),
                        canadianRetailPrice = moneyOf(150.0, CurrencyUnit.CAD),
                        ukWholesalePrice = moneyOf(75.0, CurrencyUnit.GBP),
                        ukRetailPrice = moneyOf(150.0, CurrencyUnit.GBP),
                        euWholesalePrice = moneyOf(75.0, CurrencyUnit.EUR),
                        euRetailPrice = moneyOf(150.0, CurrencyUnit.EUR),
                        minOrderQuantity = 4,
                        minOrderQuantityType = MinOrderQuantityType.CASE_PACK,
                        option1Name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_4_option_type"),
                        option1Value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_4_options_1"),
                        option2Name = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_type_1"),
                        option2Value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_4_options_2"),
                        productType = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_4_product_type"),
                        madeInCountry = Country.USA,
                        fabricContent = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_fabric_content"),
                        attributes = mutableMapOf(
                            CARE_INSTRUCTIONS to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get(
                                            "xlsx_bulk_uploader.vbs_v2.example.product_2_care_instructions",
                                        ),
                                    ),
                                ),
                            ),
                            SEASON to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_2_season"),
                                    ),
                                ),
                            ),
                            PRIMARY_OCCASION to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.occasion"),
                                    ),
                                ),
                            ),
                            SECONDARY_OCCASION to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get(
                                            "xlsx_bulk_uploader.vbs_v2.headers.example.secondary_occasion",
                                        ),
                                    ),
                                ),
                            ),
                            PRIMARY_AESTHETIC to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get(
                                            "xlsx_bulk_uploader.vbs_v2.headers.example.secondary_aesthetic",
                                        ),
                                    ),
                                ),
                            ),
                            PRIMARY_FIT to ProductTaxonomyAttributeValues(
                                values = listOf(
                                    ProductTaxonomyAttributeValue(
                                        value_ = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.fit"),
                                    ),
                                ),
                            ),
                        ),
                        preorderable = true,
                        shipByStartDate = getExampleDateRelativeToNow(7),
                        shipByEndDate = getExampleDateRelativeToNow(14),
                    ),
                ),
            )
        }

    private val titleRows: List<WritableRow>
        get() {
            val overflowTitleCelType = CellType.StylizedCell(
                typeTag = CellType.String,
                dataFormat = XlsxFormat.TEXT,
                verticalAlignment = XlsxVerticalAlignment.TOP,
                isLocked = true,
                hasTextWrapping = false,
                isBolded = true,
                fontHeight = SUBTITLE_FONT_SIZE,
            )

            val overflowCellType = CellType.StylizedCell(
                typeTag = CellType.String,
                dataFormat = XlsxFormat.TEXT,
                verticalAlignment = XlsxVerticalAlignment.TOP,
                isLocked = true,
                hasTextWrapping = false,
            )

            return listOf(
                WritableRow(
                    rowNumber = 3,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowTitleCelType,
                            value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_no_variants_title"),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 4,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowCellType,
                            value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_no_variants_subtitle"),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 10,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowTitleCelType,
                            value = stringTranslator.get(
                                "xlsx_bulk_uploader.vbs_v2.example.product_multiple_sizes_colors_title",
                            ),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 11,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowCellType,
                            value = stringTranslator
                                .get("xlsx_bulk_uploader.vbs_v2.example.product_multiple_sizes_colors_subtitle"),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 17,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowTitleCelType,
                            value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_multiple_options_title"),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 18,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowCellType,
                            value = stringTranslator.get(
                                "xlsx_bulk_uploader.vbs_v2.example.product_multiple_options_subtitle",
                            ),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 25,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowTitleCelType,
                            value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_sold_prepacks_title"),
                        ),
                    ),
                ),
                WritableRow(
                    rowNumber = 26,
                    cells = listOf(
                        WritableCell(
                            columnIndex = 1,
                            type = overflowCellType,
                            value = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.example.product_sold_prepacks_subtitle"),
                        ),
                    ),
                ),
            )
        }
}

private fun WritableCell.addSurroundingBorders(index: Int): WritableCell {
    val newStyle = type.cellStyle.copy(
        horizontalAlignment = XlsxHorizontalAlignment.LEFT,
        topBorder = borderStyle,
        bottomBorder = borderStyle,
        leftBorder = borderStyle,
        rightBorder = borderStyle,
    )

    val newType: CellType.StylizedCell = when (type) {
        is CellType.StylizedCell -> CellType.StylizedCell((type as CellType.StylizedCell).typeTag, newStyle)
        CellType.Boolean,
        is CellType.Currency,
        CellType.Date,
        CellType.Decimal,
        CellType.Hyperlink,
        CellType.Integer,
        CellType.Percentage,
        CellType.String,
        -> CellType.StylizedCell(type, newStyle)
    }

    return WritableCell(
        columnIndex = index + 1,
        type = newType,
        value = value,
    )
}

/**
 * Append left border, text, blank and right border cell to a row, used for Instruction V2 validation sheet
 * All column offset values are relative to the sheet, and they must be distinct otherwise the corresponding
 * cell's values and styles would be overridden
 */
private fun WritableSheet.Builder.addInstructionV2TextsBody(
    columnIndex: Int,
    leftBorderColumnOffset: Int,
    blankColumnOffset: Int,
    rightBorderColumnOffset: Int,
    vararg texts: Pair<String, CellType>,
): WritableSheet.Builder {
    require(columnIndex != leftBorderColumnOffset && leftBorderColumnOffset != rightBorderColumnOffset)
    return addRows(
        texts.mapIndexed { index, (text, cellType) ->
            WritableRow(
                rowNumber = rows.size + index + 1,
                cells = listOf(
                    WritableCell(
                        columnIndex = leftBorderColumnOffset,
                        type = CellType.StylizedCell(
                            typeTag = CellType.String,
                            leftBorder = borderStyle,
                        ),
                        value = null,
                    ),
                    WritableCell(
                        columnIndex = columnIndex,
                        type = cellType,
                        value = text,
                    ),
                    WritableCell(
                        columnIndex = blankColumnOffset,
                        type = CellType.String,
                        value = null,
                    ),
                    WritableCell(
                        columnIndex = rightBorderColumnOffset,
                        type = CellType.StylizedCell(
                            typeTag = CellType.String,
                            rightBorder = borderStyle,
                        ),
                        value = null,
                    ),
                ),
            )
        },
    )
}

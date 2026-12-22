package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.COLUMN_NOT_FOUND_INDEX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_FIELD_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.CHAR_LIMIT
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.NAME
import com.faire.catalogs.bulk_products.service.EditableTariffCodeColumn.Companion.TARIFF_VALUE_LENGTH
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.money.CurrencyUnitConstants
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionPriceConstraints
import com.faire.xlsx.cells.CellRange
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.WritableCell
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnDefinition.PermissibleValues.Mandatory
import com.faire.xlsx.columns.ColumnDefinition.PermissibleValues.Suggested
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableDecimalColumn
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.formula.BinaryFunction
import com.faire.xlsx.formula.CellReference
import com.faire.xlsx.formula.Expression
import com.faire.xlsx.formula.MultiArgFunction
import com.faire.xlsx.formula.NumericOperand
import com.faire.xlsx.formula.StringValue
import com.faire.xlsx.formula.TernaryFunction
import com.faire.xlsx.formula.UnaryFunction
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.sheets.validation.CustomFormulaValidation
import com.faire.xlsx.sheets.validation.DateValidation
import com.faire.xlsx.sheets.validation.DropDownValidation
import com.faire.xlsx.sheets.validation.IntegerRangeValidation
import com.faire.xlsx.sheets.validation.PositiveDecimalValidation
import com.faire.xlsx.sheets.validation.PositiveIntegerValidation
import com.faire.xlsx.sheets.validation.SheetValidation
import com.faire.xlsx.sheets.validation.TextLengthValidation
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter.AUTO_FIT_ROW_HEIGHT
import jakarta.inject.Inject
import org.apache.poi.ss.SpreadsheetVersion
import org.joda.money.CurrencyUnit

internal abstract class SheetsGenerator(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
) {

    @Inject
    private lateinit var productOptionPriceConstraints: ProductOptionPriceConstraints

    protected fun getColumnDefinitionsSheet(
        productSheetColumnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        columnDefinitionSheetValueGetter: ((ColumnIdentifier) -> ColumnDefinitionSheetValues),
    ): WritableSheet {
        val columnDefinitions = listOf(
            Pair(stringTranslator.get("xlsx_bulk_uploader.column_definitions.column_name_title"), 20),
            Pair(stringTranslator.get("xlsx_bulk_uploader.column_definitions.description_title"), 60),
            Pair(stringTranslator.get("xlsx_bulk_uploader.column_definitions.valid_values_title"), 50),
            Pair(stringTranslator.get("xlsx_bulk_uploader.column_definitions.necessity_title"), 30),
            Pair(stringTranslator.get("xlsx_bulk_uploader.column_definitions.can_differ_title"), 60),
        ).mapIndexed { columnIndex, (columnText, columnWidth) ->
            ReadOnlyStringColumn<ProductOrOptionData>(
                columnIndex = columnIndex,
                displayName = columnText,
                identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
                writeFunction = { null },
                width = columnWidth,
            )
        }

        val headerRow = WritableRow(
            rowNumber = 1,
            cells = columnDefinitions.map { it.writeHeader() },
        )

        val rows = productSheetColumnDefinitions.mapIndexed { idx, columnDefinition ->
            val columnDefinitionValues = columnDefinitionSheetValueGetter(columnDefinition.identifier)
            WritableRow(
                rowNumber = idx + 2,
                cells = listOf(
                    columnDefinition.displayName,
                    columnDefinitionValues.descriptionText,
                    columnDefinitionValues.validValuesText,
                    columnDefinitionValues.mandatoryOrOptionalText,
                    columnDefinitionValues.canDifferAcrossOptionsText,
                ).mapIndexed { columnIndex, value -> WritableCell(columnIndex, CellType.String, value) },
            )
        }

        return WritableSheet(
            name = bulkUploaderLocalizedStrings.getDefinitions(),
            rows = listOf(headerRow) + rows,
            configuration = SheetConfiguration(
                numHeaderRows = 1,
                columnDefinitions = columnDefinitions,
                makeAllStringCellsReadOnly = true,
                boldHeaderRowIndices = listOf(DISPLAY_NAME_ROW_INDEX),
                defaultRowHeight = AUTO_FIT_ROW_HEIGHT,
            ),
        )
    }

    private fun columnToDataOptionsSheetHeaderName(column: ColumnDefinition<ProductOrOptionData>): String {
        return getColumnIdentifiersToLocalizedDataOptionColumnHeaders(column)
    }

    protected fun getDataOptionsSheet(
        productsColumnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
    ): WritableSheet {
        val filteredColumnDefinitions = productsColumnDefinitions
            .asSequence()
            .filter { it.getPermissibleValues() != null }
            .distinctBy { columnToDataOptionsSheetHeaderName(it) }
            .toList()

        val columnDefinitions = filteredColumnDefinitions.mapIndexed { columnIndex, column ->
            ReadOnlyStringColumn<ProductOrOptionData>(
                columnIndex = columnIndex,
                displayName = columnToDataOptionsSheetHeaderName(column),
                identifier = ProductColumnIdentifier.INSTRUCTIONS, // Not used
                writeFunction = { null },
                width = 25, // Chosen because it looks reasonable
            )
        }

        val headerRow = WritableRow(rowNumber = 1, cells = columnDefinitions.map { it.writeHeader() })

        val options = filteredColumnDefinitions.map { it.getPermissibleValues()!!.values }
        val numValueRows = options.maxOf { it.size }

        val rows: List<WritableRow> = (0 until numValueRows).map { valueIdx ->
            WritableRow(
                rowNumber = 2 + valueIdx,
                cells = options.mapIndexed { columnIdx, values ->
                    WritableCell(columnIdx, CellType.String, if (values.size > valueIdx) values[valueIdx] else null)
                },
            )
        }

        return WritableSheet(
            name = bulkUploaderLocalizedStrings.getDataOptions(),
            rows = listOf(headerRow) + rows,
            configuration = SheetConfiguration(
                numHeaderRows = 1,
                columnDefinitions = columnDefinitions,
                makeAllStringCellsReadOnly = true,
                boldHeaderRowIndices = listOf(DISPLAY_NAME_ROW_INDEX),
            ),
        )
    }

    protected fun getDropDownValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
    ): List<DropDownValidation> {
        val columnsWithOptions = columnDefinitions
            .asSequence()
            .filter { it.getPermissibleValues() != null }
            .map { columnToDataOptionsSheetHeaderName(it) }
            .distinct()
            .toList()

        return columnDefinitions.mapIndexedNotNull { index, column ->
            val dataOptionColumnIndex = columnsWithOptions.indexOf(columnToDataOptionsSheetHeaderName(column))
                .takeUnless { it == COLUMN_NOT_FOUND_INDEX }
                ?: return@mapIndexedNotNull null

            val (options, suggestOnly) = when (val values = column.getPermissibleValues()!!) {
                is Mandatory -> Pair(values.values, false)
                is Suggested -> Pair(values.values, true)
            }

            DropDownValidation(
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, index),
                referenceListRange = CellRange(
                    sheetName = bulkUploaderLocalizedStrings.getDataOptions(),
                    rowStart = 1, // Exclude header
                    rowEnd = options.size,
                    columnStart = dataOptionColumnIndex,
                ),
                errorTitle = if (suggestOnly) null else stringTranslator.get("xlsx_bulk_uploader.validation.invalid_choice"),
                errorBody = if (suggestOnly) {
                    null
                } else {
                    stringTranslator.get(
                        "xlsx_bulk_uploader.validation.having_trouble",
                        bulkUploaderLocalizedStrings.getDataOptions(),
                    )
                },
            )
        }
    }

    protected fun getTextLengthValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
    ): List<TextLengthValidation> {
        return columnDefinitions.mapIndexedNotNull { index, column ->
            val maxLength = column.maxValueLength
                ?: customizationNameMaxLength(column.identifier)
                ?: return@mapIndexedNotNull null
            // Option 1-3 Names should also be max 255 but we can't do both suggested values & max length validation
            // so we skip the max length validation here and handle it in code rather than in the sheet
            if (column.identifier == OPTION_1_NAME ||
                column.identifier == OPTION_2_NAME ||
                column.identifier == OPTION_3_NAME
            ) {
                return@mapIndexedNotNull null
            }

            TextLengthValidation(
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, index),
                maxTextLength = maxLength,
                errorTitle = stringTranslator.get("xlsx_bulk_uploader.validation.text_length.title", column.displayName),
                errorBody = stringTranslator.get(
                    "xlsx_bulk_uploader.validation.text_length.body",
                    column.displayName,
                    maxLength,
                ),
            )
        }
    }

    private fun customizationNameMaxLength(identifier: ColumnIdentifier): Int? {
        if (CustomizationGroupColumns.columnFor(identifier)?.field != NAME) return null
        return CUSTOMIZATION_FIELD_NAME_MAX_LENGTH
    }

    protected open fun getCustomValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
        brandToken: Token<BRAND>,
    ): List<SheetValidation> {
        val customValidations = mutableListOf<SheetValidation>()

        val wholesaleIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.USD_PRICE_WHOLESALE }
        if (wholesaleIdx != COLUMN_NOT_FOUND_INDEX) {
            customValidations.add(
                PositiveDecimalValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, wholesaleIdx),
                    errorTitle = columnDefinitions[wholesaleIdx].displayName,
                    errorBody = stringTranslator.get(
                        "xlsx_bulk_uploader.validation.wholesale_price",
                        bulkUploaderLocalizedStrings.getWholeSalePriceGreaterThan(CurrencyUnit.USD),
                    ),
                    columnIdentifier = ProductColumnIdentifier.USD_PRICE_WHOLESALE,
                ),
            )
        }

        val retailIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.USD_PRICE_RETAIL }
        if (retailIdx != COLUMN_NOT_FOUND_INDEX) {
            val retailPriceCell = CellReference(validatedRangeRowStart, retailIdx)
            val wholesalePriceCell = CellReference(validatedRangeRowStart, wholesaleIdx)
            val maxRetailPriceCents = productOptionPriceConstraints.getMaxRetailPrice(brandToken, CurrencyUnit.USD)
                .amountCents!! / 100
            customValidations.add(
                CustomFormulaValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, retailIdx),
                    formula = MultiArgFunction.And(
                        Expression.LessThanOrEquals(
                            Expression.Multiply(wholesalePriceCell, NumericOperand("1.25")),
                            retailPriceCell,
                        ),
                        Expression.LessThanOrEquals(
                            retailPriceCell,
                            Expression.Multiply(wholesalePriceCell, NumericOperand("10")),
                        ),
                        Expression.LessThan(
                            retailPriceCell,
                            NumericOperand(maxRetailPriceCents.toString()),
                        ),
                    ).toFormula(),
                    errorTitle = columnDefinitions[retailIdx].displayName,
                    errorBody = stringTranslator.get(
                        "xlsx_bulk_uploader.validation.retail_price",
                        bulkUploaderLocalizedStrings.getRetailPriceMinMultipleOfWholesale(brandToken),
                        bulkUploaderLocalizedStrings.getRetailPriceMaxMultipleOfWholesale(brandToken),
                        bulkUploaderLocalizedStrings.getMaxRetailPrice(CurrencyUnit.USD),
                    ),
                    columnIdentifier = ProductColumnIdentifier.USD_PRICE_RETAIL,
                ),
            )
        }

        val caseIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.CASE_QUANTITY }
        customValidations.add(
            PositiveIntegerValidation(
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, caseIdx),
                errorTitle = columnDefinitions[caseIdx].displayName,
                errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.positive_integer"),
                columnIdentifier = ProductColumnIdentifier.CASE_QUANTITY,
            ),
        )

        val moqIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY }
        val moqCell = CellReference(validatedRangeRowStart, moqIdx)
        val caseCell = CellReference(validatedRangeRowStart, caseIdx)
        val sellingMethodIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.SELLING_METHOD }

        customValidations.add(
            generateCustomValidationForMoq(
                columnDefinitions = columnDefinitions,
                validatedRangeRowStart = validatedRangeRowStart,
                moqIndex = moqIdx,
                moqCell = moqCell,
                caseCell = caseCell,
                sellingMethodIndex = sellingMethodIdx,
            ),
        )

        val shipIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.SHIP_BY_START_DATE }
        if (shipIdx != COLUMN_NOT_FOUND_INDEX) {
            val shipCell = CellReference(validatedRangeRowStart, shipIdx).toString()
            customValidations.add(
                DateValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, shipIdx),
                    errorTitle = columnDefinitions[shipIdx].displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.ship_v1"),
                    minDateString = DateValidation.TODAY_STRING,
                    maxDateString = "${DateValidation.TODAY_STRING}+730",
                    columnIdentifier = ProductColumnIdentifier.SHIP_BY_START_DATE,
                ),
            )

            val shipEndIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.SHIP_BY_END_DATE }
            customValidations.add(
                DateValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, shipEndIdx),
                    errorTitle = columnDefinitions[shipEndIdx].displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.ship_end"),
                    minDateString = shipCell,
                    columnIdentifier = ProductColumnIdentifier.SHIP_BY_END_DATE,
                ),
            )

            val orderIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.ORDER_BY_DATE }
            customValidations.add(
                DateValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, orderIdx),
                    errorTitle = columnDefinitions[orderIdx].displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.order"),
                    maxDateString = shipCell,
                    columnIdentifier = ProductColumnIdentifier.ORDER_BY_DATE,
                ),
            )
        }

        customValidations.addAll(
            buildCurrencyWholesaleRetailPriceValidations(
                columnDefinitions = columnDefinitions,
                validatedRangeRowStart = validatedRangeRowStart,
                wholesaleColumnIdentifier = CAD_PRICE_WHOLESALE,
                retailColumnIdentifier = CAD_PRICE_RETAIL,
                currency = CurrencyUnit.CAD,
                brandToken = brandToken,
            ),
        )
        customValidations.addAll(
            buildCurrencyWholesaleRetailPriceValidations(
                columnDefinitions = columnDefinitions,
                validatedRangeRowStart = validatedRangeRowStart,
                wholesaleColumnIdentifier = GBP_PRICE_WHOLESALE,
                retailColumnIdentifier = GBP_PRICE_RETAIL,
                currency = CurrencyUnit.GBP,
                brandToken = brandToken,
            ),
        )
        customValidations.addAll(
            buildCurrencyWholesaleRetailPriceValidations(
                columnDefinitions = columnDefinitions,
                validatedRangeRowStart = validatedRangeRowStart,
                wholesaleColumnIdentifier = EUR_PRICE_WHOLESALE,
                retailColumnIdentifier = EUR_PRICE_RETAIL,
                currency = CurrencyUnit.EUR,
                brandToken = brandToken,
            ),
        )
        customValidations.addAll(
            buildCurrencyWholesaleRetailPriceValidations(
                columnDefinitions = columnDefinitions,
                validatedRangeRowStart = validatedRangeRowStart,
                wholesaleColumnIdentifier = AUD_PRICE_WHOLESALE,
                retailColumnIdentifier = AUD_PRICE_RETAIL,
                currency = CurrencyUnit.AUD,
                brandToken = brandToken,
            ),
        )
        customValidations.addAll(
            buildCurrencyWholesaleRetailPriceValidations(
                columnDefinitions = columnDefinitions,
                validatedRangeRowStart = validatedRangeRowStart,
                wholesaleColumnIdentifier = MXN_PRICE_WHOLESALE,
                retailColumnIdentifier = MXN_PRICE_RETAIL,
                currency = CurrencyUnitConstants.MXN,
                brandToken = brandToken,
            ),
        )

        val customizeMoqIdx = columnDefinitions.indexOfFirst { it.identifier == CUSTOMIZATION_MOQ }
        if (customizeMoqIdx != COLUMN_NOT_FOUND_INDEX) {
            val customizeMoqCell = CellReference(validatedRangeRowStart, customizeMoqIdx)
            customValidations.add(
                CustomFormulaValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, customizeMoqIdx),
                    formula = MultiArgFunction.And(
                        MultiArgFunction.Or(
                            UnaryFunction.IsBlank(caseCell),
                            Expression.Equals(
                                BinaryFunction.IfError(
                                    BinaryFunction.Mod(customizeMoqCell, caseCell),
                                    NumericOperand("1"),
                                ),
                                NumericOperand("0"),
                            ),
                        ),
                        Expression.LessThanOrEquals(caseCell, moqCell),
                        Expression.LessThanOrEquals(moqCell, customizeMoqCell),
                    ).toFormula(),
                    errorTitle = columnDefinitions[customizeMoqIdx].displayName,
                    errorBody = stringTranslator.get(
                        "xlsx_bulk_uploader.validation.custom_moq",
                        mapOf(
                            "moqHeader" to columnDefinitions[customizeMoqIdx].displayName,
                            "minOrderQuantityHeader" to columnDefinitions[moqIdx].displayName,
                            "caseSizeHeader" to columnDefinitions[caseIdx].displayName,
                        ),
                    ),
                    columnIdentifier = CUSTOMIZATION_MOQ,
                ),
            )
        }

        val inputLimitIdx = columnDefinitions.indexOfFirst { it.identifier == CUSTOMIZATION_INPUT_LIMIT }
        if (inputLimitIdx != COLUMN_NOT_FOUND_INDEX) {
            val inputLimitCell = CellReference(validatedRangeRowStart, inputLimitIdx)
            customValidations.add(
                CustomFormulaValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, inputLimitIdx),
                    formula = Expression.LessThanOrEquals(inputLimitCell, NumericOperand("1000")).toFormula(),
                    errorTitle = columnDefinitions[inputLimitIdx].displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.input_limit"),
                    columnIdentifier = CUSTOMIZATION_INPUT_LIMIT,
                ),
            )
        }

        val alcoholByVolumeIdx = columnDefinitions.indexOfFirst { it.identifier == ALCOHOL_BY_VOLUME_V2 }
        if (alcoholByVolumeIdx != COLUMN_NOT_FOUND_INDEX) {
            val inputLimitCell = CellReference(validatedRangeRowStart, alcoholByVolumeIdx)
            customValidations.add(
                CustomFormulaValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, alcoholByVolumeIdx),
                    formula = Expression.LessThanOrEquals(inputLimitCell, NumericOperand("1")).toFormula(),
                    errorTitle = columnDefinitions[alcoholByVolumeIdx].displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.valid_numeric_range", 100),
                    columnIdentifier = ALCOHOL_BY_VOLUME_V2,
                    shouldRejectInput = true,
                ),
            )
        }

        val restockDateIdx = columnDefinitions.indexOfFirst { it.identifier == ProductColumnIdentifier.RESTOCK_DATE }
        if (restockDateIdx != COLUMN_NOT_FOUND_INDEX) {
            customValidations.add(
                DateValidation(
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, restockDateIdx),
                    errorTitle = columnDefinitions[restockDateIdx].displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.restock_date"),
                    minDateString = DateValidation.TODAY_STRING,
                    columnIdentifier = ProductColumnIdentifier.RESTOCK_DATE,
                ),
            )
        }

        val tariffCodeValidation = buildTariffCodeValidation(columnDefinitions, validatedRangeRowStart)
        if (tariffCodeValidation != null) {
            customValidations.add(tariffCodeValidation)
        }

        customValidations.addAll(buildMaxDecimalColumnValueValidations(columnDefinitions, validatedRangeRowStart))
        customValidations.addAll(buildCustomizationCharLimitValidations(columnDefinitions, validatedRangeRowStart))

        return customValidations
    }

    private fun buildCustomizationCharLimitValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
    ): List<SheetValidation> {
        return columnDefinitions.mapIndexedNotNull { index, column ->
            if (CustomizationGroupColumns.columnFor(column.identifier)?.field != CHAR_LIMIT) {
                return@mapIndexedNotNull null
            }

            IntegerRangeValidation(
                minValue = CUSTOMIZATION_CHAR_LIMIT_MIN,
                maxValue = CUSTOMIZATION_CHAR_LIMIT_MAX,
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, index),
                errorTitle = column.displayName,
                errorBody = stringTranslator.get(
                    "xlsx_bulk_uploader.error.customization_char_limit_out_of_range",
                    mapOf(
                        "header" to column.displayName,
                        "maxCharLimit" to CUSTOMIZATION_CHAR_LIMIT_MAX.toString(),
                    ),
                ),
                columnIdentifier = column.identifier,
            )
        }
    }

    private fun buildMaxDecimalColumnValueValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
    ): List<SheetValidation> {
        return columnDefinitions.withIndex()
            .asSequence()
            .filter { indexedColumn -> indexedColumn.value is EditableDecimalColumn }
            .map { indexedColumn ->
                val decimalColumn = indexedColumn.value as EditableDecimalColumn
                val maxValue = decimalColumn.maxValueExclusive
                CustomFormulaValidation(
                    formula = Expression.LessThan(
                        CellReference(validatedRangeRowStart, indexedColumn.index),
                        NumericOperand(maxValue.toString()),
                    ).toFormula(),
                    validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, indexedColumn.index),
                    errorTitle = decimalColumn.displayName,
                    errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.valid_numeric_range", maxValue),
                    columnIdentifier = decimalColumn.identifier,
                )
            }
            .toList()
    }

    private fun buildCurrencyWholesaleRetailPriceValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
        wholesaleColumnIdentifier: ProductColumnIdentifier,
        retailColumnIdentifier: ProductColumnIdentifier,
        currency: CurrencyUnit,
        brandToken: Token<BRAND>,
    ): List<SheetValidation> {
        val validation = mutableListOf<SheetValidation>()

        val wholesaleIdx = columnDefinitions.indexOfFirst { it.identifier == wholesaleColumnIdentifier }
        if (wholesaleIdx < 0) return validation
        val wholesaleCell = CellReference(validatedRangeRowStart, wholesaleIdx)

        validation.add(
            CustomFormulaValidation(
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, wholesaleIdx),
                errorTitle = columnDefinitions[wholesaleIdx].displayName,
                errorBody = stringTranslator.get("xlsx_bulk_uploader.onboarding.validation.wholesale_price"),
                columnIdentifier = wholesaleColumnIdentifier,
                formula = MultiArgFunction.Or(
                    UnaryFunction.IsBlank(
                        wholesaleCell,
                    ),
                    Expression.GreaterThan(
                        wholesaleCell,
                        NumericOperand("0"),
                    ),
                ).toFormula(),
            ),
        )

        val retailIdx = columnDefinitions.indexOfFirst { it.identifier == retailColumnIdentifier }
        if (retailIdx < 0) return validation
        val retailCell = CellReference(validatedRangeRowStart, retailIdx)
        val maxRetailPriceCents = productOptionPriceConstraints.getMaxRetailPrice(brandToken, currency)
            .amountCents!! / 100

        validation.add(
            CustomFormulaValidation(
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, retailIdx),
                errorTitle = columnDefinitions[retailIdx].displayName,
                errorBody = stringTranslator.get(
                    "xlsx_bulk_uploader.onboarding.validation.retail_price_with_max",
                    mapOf(
                        "currency" to currency.code,
                        "maxRetailPrice" to bulkUploaderLocalizedStrings.getMaxRetailPrice(currency),
                    ),
                ),
                columnIdentifier = retailColumnIdentifier,
                formula = MultiArgFunction.Or(
                    MultiArgFunction.And(
                        UnaryFunction.IsBlank(wholesaleCell),
                        UnaryFunction.IsBlank(retailCell),
                    ),
                    MultiArgFunction.And(
                        UnaryFunction.Not(UnaryFunction.IsBlank(wholesaleCell)),
                        Expression.GreaterThanOrEquals(
                            retailCell,
                            Expression.Multiply(wholesaleCell, NumericOperand("1.25")),
                        ),
                        Expression.LessThanOrEquals(
                            retailCell,
                            Expression.Multiply(wholesaleCell, NumericOperand("10")),
                        ),
                        Expression.LessThan(
                            retailCell,
                            NumericOperand(maxRetailPriceCents.toString()),
                        ),
                    ),
                ).toFormula(),
            ),
        )

        return validation
    }

    private fun buildTariffCodeValidation(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
    ): SheetValidation? {
        val hs6TariffCodeIdx = columnDefinitions.indexOfFirst { it.identifier == TARIFF_CODE }
        if (hs6TariffCodeIdx == COLUMN_NOT_FOUND_INDEX) return null
        val hs6TariffCodeCell = CellReference(validatedRangeRowStart, hs6TariffCodeIdx)

        // remove "," and "." before checking
        val normalizedCellValues = TernaryFunction.Substitute(
            referenceText = TernaryFunction.Substitute(
                referenceText = hs6TariffCodeCell,
                old = StringValue(","),
                new = StringValue(""),
            ),
            old = StringValue("."),
            new = StringValue(""),
        )

        return CustomFormulaValidation(
            validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, hs6TariffCodeIdx),
            formula = MultiArgFunction.And(
                UnaryFunction.IsNumber(UnaryFunction.Value(normalizedCellValues)),
                Expression.Equals(
                    UnaryFunction.Len(normalizedCellValues),
                    NumericOperand(TARIFF_VALUE_LENGTH.toString()),
                ),
            ).toFormula(),
            errorTitle = columnDefinitions[hs6TariffCodeIdx].displayName,
            errorBody = stringTranslator.get(
                "xlsx_bulk_uploader.validation.custom_tariff",
                columnDefinitions[hs6TariffCodeIdx].displayName,
            ),
            columnIdentifier = TARIFF_CODE,
        )
    }

    // Values for "Data Options" and validation on "Products"
    private fun getColumnIdentifiersToLocalizedDataOptionColumnHeaders(
        column: ColumnDefinition<ProductOrOptionData>,
    ): String {
        return when (column.identifier) {
            OPTION_1_NAME, OPTION_2_NAME, OPTION_3_NAME ->
                stringTranslator.get("xlsx_bulk_uploader.sheets.data_options.suggested_option_names")

            SECONDARY_AESTHETIC -> stringTranslator.get("xlsx_bulk_uploader.aesthetic_header")
            SECONDARY_FIT -> stringTranslator.get("xlsx_bulk_uploader.fit_header")
            SECONDARY_OCCASION -> stringTranslator.get("xlsx_bulk_uploader.occasion_header")
            else -> column.displayName
        }
    }

    protected fun getProductsSheetCellRange(rowStartIdx: Int, columnIdx: Int): CellRange {
        return CellRange(
            sheetName = bulkUploaderLocalizedStrings.getProducts(),
            rowStart = rowStartIdx,
            rowEnd = SpreadsheetVersion.EXCEL2007.maxRows - 1,
            columnStart = columnIdx,
        )
    }

    protected fun generateProductHeaderRows(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        columnDefinitionSheetValueGetter: ((ColumnIdentifier) -> ColumnDefinitionSheetValues),
    ): List<WritableRow> {
        val columnNameCells = columnDefinitions.map { it.writeHeader() }
        val additionalHeaderCells = columnDefinitions.mapIndexed { columnIndex, column ->
            val columnDefinitionValues = columnDefinitionSheetValueGetter(column.identifier)

            WritableCell(
                columnIndex = columnIndex,
                type = CellType.String,
                value = columnDefinitionValues.mandatoryOrOptionalText,
            )
        }

        val identifierCells = columnDefinitions.map { it.writeIdentifier() }

        return listOf(
            WritableRow(rowNumber = 1, cells = columnNameCells),
            WritableRow(rowNumber = 2, cells = additionalHeaderCells),
            WritableRow(rowNumber = 3, cells = identifierCells),
        )
    }

    protected fun generateProductHeaderRowsV2(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        columnDefinitionSheetValueGetter: ((ColumnIdentifier) -> ColumnDefinitionSheetValues),
    ): List<WritableRow> {
        val columnNameCells = columnDefinitions.map { it.writeHeader() }

        val additionalHeaderCells = columnDefinitions.map { column ->
            val columnDefinitionValues = columnDefinitionSheetValueGetter(column.identifier)

            WritableCell(
                columnIndex = column.columnIndex,
                type = CellType.String,
                value = columnDefinitionValues.mandatoryOrOptionalText,
            )
        }

        val descriptionHeaderCells = columnDefinitions.map { column ->
            val columnDefinitionValues = columnDefinitionSheetValueGetter(column.identifier)
            WritableCell(
                columnIndex = column.columnIndex,
                type = CellType.String,
                value = columnDefinitionValues.descriptionText,
            )
        }

        val exampleHeaderCells = columnDefinitions.map { column ->
            val columnDefinitionValues = columnDefinitionSheetValueGetter(column.identifier)
            WritableCell(
                columnIndex = column.columnIndex,
                type = CellType.String,
                value = columnDefinitionValues.exampleText,
            )
        }

        val identifierCells = columnDefinitions.map { it.writeIdentifier() }

        return listOf(
            WritableRow(rowNumber = 1, cells = additionalHeaderCells),
            WritableRow(rowNumber = 2, cells = columnNameCells),
            WritableRow(rowNumber = 3, cells = descriptionHeaderCells),
            WritableRow(rowNumber = 4, cells = exampleHeaderCells),
            WritableRow(rowNumber = 5, cells = identifierCells),
        )
    }

    private fun generateCustomValidationForMoq(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
        moqIndex: Int,
        moqCell: CellReference,
        caseCell: CellReference,
        sellingMethodIndex: Int,
    ): CustomFormulaValidation {
        val moqAndCaseFormulaFunction = MultiArgFunction.And(
            // catch cases when denominator is blank, in this case we can always fail
            // the check without causing an error
            Expression.Equals(
                BinaryFunction.IfError(
                    BinaryFunction.Mod(moqCell, caseCell),
                    NumericOperand("1"),
                ),
                NumericOperand("0"),
            ),
            Expression.LessThanOrEquals(caseCell, moqCell),
        )

        val finalFormulaFunction = if (sellingMethodIndex == COLUMN_NOT_FOUND_INDEX) {
            moqAndCaseFormulaFunction
        } else {
            MultiArgFunction.Or(
                moqAndCaseFormulaFunction,
                MultiArgFunction.And(
                    // trigger only when case size is blank
                    UnaryFunction.IsBlank(caseCell),
                    Expression.Equals(
                        CellReference(
                            rowIndex = validatedRangeRowStart,
                            columnIndex = sellingMethodIndex,
                        ),
                        StringValue(stringTranslator.get("xlsx_bulk_uploader.by_the_item_selling_method")),
                    ),
                ),
            )
        }

        return CustomFormulaValidation(
            validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, moqIndex),
            formula = finalFormulaFunction.toFormula(),
            errorTitle = columnDefinitions[moqIndex].displayName,
            errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.moq"),
            columnIdentifier = ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY,
        )
    }

    companion object {
        const val DISPLAY_NAME_ROW_INDEX = 0
        const val ADDITIONAL_HEADER_ROW_INDEX = 1
    }
}

private const val CUSTOMIZATION_CHAR_LIMIT_MIN = 1

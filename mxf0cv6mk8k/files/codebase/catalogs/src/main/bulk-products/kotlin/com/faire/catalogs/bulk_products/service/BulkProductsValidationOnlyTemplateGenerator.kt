package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyColumnSetGeneratorV2
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductToProductOrOptionDataConverter
import com.faire.catalogs.bulk_products.service.SheetsGenerator
import com.faire.catalogs.bulk_products.service.VbsTemplateInformationSheetData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.xlsx.cache.XlsxBorderStyles
import com.faire.xlsx.cache.XlsxVerticalAlignment
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.columns.BulkImportTemplateType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val EXAMPLE_PRODUCTS = listOf<Product>()

@Singleton
internal class BulkProductsValidationOnlyTemplateGenerator @Inject constructor(
    private val columnSetGeneratorV2: BulkProductsValidationOnlyColumnSetGeneratorV2,
    private val vbsTemplateInformationSheetData: VbsTemplateInformationSheetData,
    private val productToProductOrOptionDataConverter: ProductToProductOrOptionDataConverter,
    stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
) : SheetsGenerator(stringTranslator, bulkUploaderLocalizedStrings) {
    fun generateTemplate(brandToken: Token<BRAND>): List<WritableSheet> {
        val columnDefinitions = columnSetGeneratorV2.generateColumnsForExporting(
            brandToken,
            // Onboarding template does not use taxonomyTypes filter
            ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
            BulkImportTemplateType.DEFAULT,
        )

        return listOf(
            getProductsSheetV2(columnDefinitions, brandToken),
            vbsTemplateInformationSheetData.getInstructionSheetV2(),
            vbsTemplateInformationSheetData.getExampleSheet(columnDefinitions),
            getDataOptionsSheet(columnDefinitions),
        )
    }

    private fun getProductsSheetV2(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        brandToken: Token<BRAND>,
    ): WritableSheet {
        val headerRows = generateProductHeaderRowsV2(
            columnDefinitions,
        ) { columnSetGeneratorV2.getColumnDefinitionSheetValues(it, brandToken) }

        val productRows = EXAMPLE_PRODUCTS
            .map { productToProductOrOptionDataConverter.convertProduct(it) }
            .mapIndexed { i, productOrOptionData ->
                WritableRow(
                    rowNumber = headerRows.size + 1 + i,
                    cells = columnDefinitions.map { it.write(productOrOptionData) },
                )
            }

        return WritableSheet(
            name = bulkUploaderLocalizedStrings.getProducts(),
            rows = headerRows + productRows,
            configuration = SheetConfiguration(
                numHeaderRows = headerRows.size,
                columnDefinitions = columnDefinitions,
                hiddenRowIndices = listOf(BulkProductsExportGenerator.IDENTIFIER_ROW_INDEX_V2),
                validations = getDropDownValidations(columnDefinitions, headerRows.size) +
                    getTextLengthValidations(columnDefinitions, headerRows.size) +
                    getCustomValidations(columnDefinitions, headerRows.size, brandToken),
                freezeFirstNColumns = 1, // Product Name
                allowColumnHeaderColorOverrides = true,
                optionalMandatoryRowIndex = 0,
                headerRowConfig = listOf(
                    // Required or Optional
                    SheetConfiguration.HeaderRowConfiguration(
                        row = 0,
                        shouldBoldText = true,
                        borders = SheetConfiguration.DrawBorderStyleConfig(
                            drawLeft = true,
                            borderStyle = XlsxBorderStyles.MEDIUM,
                            borderColor = XlsxColorEnum.INDEXED_GREY_25_PERCENT.color,
                        ),
                        textVerticalAlignment = XlsxVerticalAlignment.BOTTOM,
                    ),
                    // Display Name
                    SheetConfiguration.HeaderRowConfiguration(
                        row = 1,
                        shouldBoldText = true,
                        fontSize = 16.0,
                        borders = SheetConfiguration.DrawBorderStyleConfig(
                            drawLeft = true,
                            borderStyle = XlsxBorderStyles.MEDIUM,
                            borderColor = XlsxColorEnum.INDEXED_GREY_25_PERCENT.color,
                        ),
                        textVerticalAlignment = XlsxVerticalAlignment.TOP,
                    ),
                    // Description
                    SheetConfiguration.HeaderRowConfiguration(
                        row = 2,
                        borders = SheetConfiguration.DrawBorderStyleConfig(
                            drawLeft = true,
                            borderStyle = XlsxBorderStyles.MEDIUM,
                            borderColor = XlsxColorEnum.INDEXED_GREY_25_PERCENT.color,
                        ),
                        textVerticalAlignment = XlsxVerticalAlignment.TOP,
                    ),
                    // Example
                    SheetConfiguration.HeaderRowConfiguration(
                        row = 3,
                        borders = SheetConfiguration.DrawBorderStyleConfig(
                            drawLeft = true,
                            drawBottom = true,
                            drawTop = true,
                            borderStyle = XlsxBorderStyles.MEDIUM,
                            borderColor = XlsxColorEnum.INDEXED_GREY_25_PERCENT.color,
                        ),
                        textVerticalAlignment = XlsxVerticalAlignment.TOP,
                        shouldIgnoreColor = true,
                    ),
                ),
                lockSheet = false,
                defaultRowHeight = 30F, // We use 30F so the cell height matches text height
            ),
        )
    }
}

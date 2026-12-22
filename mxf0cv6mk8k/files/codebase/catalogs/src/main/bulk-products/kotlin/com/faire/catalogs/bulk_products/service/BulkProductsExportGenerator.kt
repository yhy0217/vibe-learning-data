package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.COLUMN_NOT_FOUND_INDEX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.service.BrandCatalogIterator
import com.faire.catalogs.bulk_products.service.BrandCatalogIterator.CatalogProductInfo
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BulkExportInformationSheetData
import com.faire.catalogs.bulk_products.service.BulkPrepackExporter
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductToProductOrOptionDataConverter
import com.faire.catalogs.bulk_products.service.SheetsGenerator
import com.faire.catalogs.bulk_products.service.StalePreorderOptionExportResolver
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.settings.Settings
import com.faire.xlsx.columns.BulkImportTemplateType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.sheets.validation.DateValidation
import com.faire.xlsx.sheets.validation.SheetValidation
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class BulkProductsExportGenerator @Inject constructor(
    private val bulkProductsColumnSetGenerator: BulkProductsColumnSetGenerator,
    private val brandCatalogIteratorFactory: BrandCatalogIterator.Factory,
    private val bulkPrepackExporter: BulkPrepackExporter,
    private val bulkExportInformationSheetData: BulkExportInformationSheetData,
    private val settings: Settings,
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val productToProductOrOptionDataConverter: ProductToProductOrOptionDataConverter,
    private val productOptionSorter: ProductOptionSorter,
    @Named("catalog-products-batch-size")
    private val catalogProductsBatchSize: Int,
    private val clock: Clock,
    private val productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor,
) : SheetsGenerator(stringTranslator, bulkUploaderLocalizedStrings) {

    fun generate(
        exportFilters: ExportProductFilters,
        sortBy: SortBy,
        brandToken: Token<BRAND>,
        columnFilters: ExportColumnFilters,
        partition: Partition? = null,
        exportTemplateType: BulkImportTemplateType = BulkImportTemplateType.DEFAULT,
    ): List<WritableSheet> {
        val productsIterator = brandCatalogIteratorFactory.create(
            pageSize = catalogProductsBatchSize,
            exportFilters = exportFilters,
            sortBy = sortBy,
            partition = partition,
        )

        return generate(
            productsIterator,
            brandToken,
            exportColumnFilters = columnFilters,
            exportTemplateType = exportTemplateType,
            productOptionTokensByProductToken = exportFilters.productOptionTokensByProductToken,
            keepsStalePreorderOptions = StalePreorderOptionExportResolver.keepsStaleOptions(exportFilters),
        )
    }

    fun generateWithoutProducts(
        brandToken: Token<BRAND>,
        exportColumnFilters: ExportColumnFilters,
    ): List<WritableSheet> {
        return generate(emptyProductsListIterator(), brandToken, exportColumnFilters = exportColumnFilters)
    }

    private fun emptyProductsListIterator(): Iterator<List<CatalogProductInfo>> {
        return listOf(listOf<CatalogProductInfo>()).iterator()
    }

    private fun generate(
        productsIterator: Iterator<List<CatalogProductInfo>>,
        brandToken: Token<BRAND>,
        exportColumnFilters: ExportColumnFilters,
        exportTemplateType: BulkImportTemplateType = BulkImportTemplateType.DEFAULT,
        productOptionTokensByProductToken: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>? = null,
        keepsStalePreorderOptions: Boolean = false,
    ): List<WritableSheet> {
        val columnDefinitions = bulkProductsColumnSetGenerator
            .generateColumnsForExporting(brandToken, exportColumnFilters, exportTemplateType)

        return listOf(
            bulkExportInformationSheetData.getInstructionsSheet(brandToken),
            getProductsSheet(
                productsIterator,
                columnDefinitions,
                brandToken,
                productOptionTokensByProductToken,
                keepsStalePreorderOptions,
            ),
            getColumnDefinitionsSheet(columnDefinitions) { columnIdentifier ->
                bulkProductsColumnSetGenerator.getColumnDefinitionSheetValues(columnIdentifier, brandToken)
            },
            getDataOptionsSheet(columnDefinitions),
        )
    }

    private fun getProductsSheet(
        productsIterator: Iterator<List<CatalogProductInfo>>,
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        brandToken: Token<BRAND>,
        productOptionTokensByProductToken: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>?,
        keepsStalePreorderOptions: Boolean,
    ): WritableSheet {
        val headerRows = generateProductHeaderRows(columnDefinitions) {
            bulkProductsColumnSetGenerator.getColumnDefinitionSheetValues(it, brandToken)
        }

        val productRows = getProductRows(
            productsIterator = productsIterator,
            columnDefinitions = columnDefinitions,
            initialRowNum = headerRows.size + 1,
            brandToken = brandToken,
            productOptionTokensByProductToken = productOptionTokensByProductToken,
            keepsStalePreorderOptions = keepsStalePreorderOptions,
        )

        return WritableSheet(
            name = bulkUploaderLocalizedStrings.getProducts(),
            rows = headerRows + productRows,
            configuration = SheetConfiguration(
                numHeaderRows = headerRows.size,
                columnDefinitions = columnDefinitions,
                hiddenRowIndices = listOf(IDENTIFIER_ROW_INDEX_V1),
                validations = getDropDownValidations(columnDefinitions, headerRows.size) +
                    getTextLengthValidations(columnDefinitions, headerRows.size) +
                    getCustomValidations(columnDefinitions, headerRows.size, brandToken),
                freezeFirstNColumns = 1, // Product Name
                allowColumnHeaderColorOverrides = true,
                boldHeaderRowIndices = listOf(DISPLAY_NAME_ROW_INDEX),
                italicizeHeaderRowIndices = listOf(ADDITIONAL_HEADER_ROW_INDEX),
                lockSheet = false,
                defaultRowHeight = 30F, // We use 30F so the cell height matches text height
            ),
        )
    }

    override fun getCustomValidations(
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        validatedRangeRowStart: Int,
        brandToken: Token<BRAND>,
    ): List<SheetValidation> {
        val customValidations = super.getCustomValidations(
            columnDefinitions,
            validatedRangeRowStart,
            brandToken,
        ).toMutableList()
        val shipIdx = columnDefinitions.indexOfFirst { it.identifier == SHIP_BY_START_DATE }
        if (shipIdx == COLUMN_NOT_FOUND_INDEX) {
            return customValidations
        }
        customValidations.removeIf { it.columnIdentifier == SHIP_BY_START_DATE }
        customValidations.add(
            DateValidation(
                validatedCellRange = getProductsSheetCellRange(validatedRangeRowStart, shipIdx),
                errorTitle = columnDefinitions[shipIdx].displayName,
                errorBody = stringTranslator.get("xlsx_bulk_uploader.validation.ship_v2"),
                maxDateString = "${DateValidation.TODAY_STRING}+730",
            ),
        )

        return customValidations
    }

    private fun getProductRows(
        productsIterator: Iterator<List<CatalogProductInfo>>,
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        initialRowNum: Int,
        brandToken: Token<BRAND>,
        productOptionTokensByProductToken: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>?,
        keepsStalePreorderOptions: Boolean,
    ): List<WritableRow> {
        val maxOptionsPerProduct = settings.get(BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS)
        val productRows = mutableListOf<WritableRow>()
        var nextRowNumber = initialRowNum
        val shouldFetchFulfillmentPreferences = columnDefinitions.any { it.identifier == FULFILLMENT_BARCODE }

        val includesFaireManagedOnHand =
            columnDefinitions.any { it.identifier == FAIRE_MANAGED_ON_HAND }

        while (productsIterator.hasNext()) {
            val catalogProductInfos = productsIterator.next()
            val products = catalogProductInfos.map { it.product }
            val productTokens = products.map { it.token!!.toToken<PRODUCT>() }
            val prepackAndItemTokensByProduct = getPrepackInfosByProductTokens(brandToken, productTokens)
            val fulfillmentPreferencesByOptionToken =
                if (shouldFetchFulfillmentPreferences) {
                    getFulfillmentPreferences(
                        products.flatMap { product ->
                            product.options.mapNotNull { it.token?.toToken<PRODUCT_OPTION>() }
                        },
                    )
                } else {
                    mapOf()
                }
            val now = clock.currentDateTime()

            val rows = catalogProductInfos
                .asSequence()
                .filter { it.product.options.size <= maxOptionsPerProduct }
                .flatMap { catalogProductInfo ->
                    val product = catalogProductInfo.product
                    val brandManagedOnHandQuantitiesByToken = catalogProductInfo.brandManagedOnHandQuantitiesByToken

                    val optionRows = productOptionSorter.sortedOptionsByVariationMapOrderIfEnabled(product).asSequence()
                        .filter { option ->
                            val requestedProductOptionTokens = productOptionTokensByProductToken?.get(product.token?.toToken())
                            val isNotExplicitlyFiltered = (
                                requestedProductOptionTokens == null ||
                                    requestedProductOptionTokens.contains(option.token?.toToken())
                                )
                            (
                                isNotExplicitlyFiltered &&
                                    option.lifecycleState != SOFT_DELETED &&
                                    StalePreorderOptionExportResolver.shouldExport(
                                        product = product,
                                        option = option,
                                        keepsStaleOptions = keepsStalePreorderOptions,
                                        now = now,
                                    ) &&
                                    !product.isOptionNotForIndividualSale(option)
                                )
                        }
                        .map { option ->
                            val optionToken = option.token?.toToken<PRODUCT_OPTION>()
                            val preferences = optionToken?.let { fulfillmentPreferencesByOptionToken[it] }
                            productToProductOrOptionDataConverter.convertProductWithOptions(
                                product = product,
                                option = option,
                                brandManagedOnHandQuantity = brandManagedOnHandQuantitiesByToken[optionToken],
                                faireManagedOnHandQuantity = if (includesFaireManagedOnHand) {
                                    catalogProductInfo.faireManagedOnHandQuantitiesByToken[optionToken]
                                        ?: InventoryQuantity.Quantity.Zero
                                } else {
                                    null
                                },
                                fulfillmentBarcode = preferences?.fulfillmentBarcodes.orEmpty().joinToString(",").ifEmpty { null },
                                continueSellingWhenOutOfStock = product.allowSalesWhenOutOfStock,
                                customLeadTime = catalogProductInfo.customLeadTime,
                            )
                        }

                    val prePackRows = prepackAndItemTokensByProduct[product.token?.toToken()]?.let { prepackAndItemTokens ->
                        bulkPrepackExporter.getPrepackRows(
                            product = product,
                            prepackItems = prepackAndItemTokens,
                            combinedAvailableQuantitiesByToken = catalogProductInfo.combinedAvailableQuantitiesByToken,
                            customLeadTime = catalogProductInfo.customLeadTime,
                        )
                    } ?: listOf()

                    optionRows + prePackRows
                }
                .mapIndexed { i, productOrOptionData ->
                    WritableRow(rowNumber = nextRowNumber + i, cells = columnDefinitions.map { it.write(productOrOptionData) })
                }
                .toList()

            nextRowNumber += rows.size
            productRows.addAll(rows)
        }
        return productRows
    }

    private fun getFulfillmentPreferences(
        optionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, FulfillmentPreferences> {
        if (optionTokens.isEmpty()) return mapOf()

        return productOptionFulfillmentPreferencesAccessor.getFulfillmentPreferencesByOptionToken(optionTokens)
    }

  /*
   * Looks up the prepacks for the given product and converts them into the appropriate data structure for exporting
   * to a xlsx spreadsheet.
   *
   * The query to fetch prepacks has been tweaked to reduce the number of queries needed as an optimization to
   * improve export speeds.
   */
    private fun getPrepackInfosByProductTokens(
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<ProductCollectionQueries.PrepackItemOfProduct>> {
        return transactor.callReplicaReadOnly { session ->
            ProductCollectionQueries.prepackItemsOfProductsByStates(
                session = session,
                brandToken = brandToken,
                productTokens = productTokens,
                states = BulkPrepackExporter.EXPORTABLE_PREPACK_COLLECTION_STATES,
            )
        }
    }

    enum class SortBy {
        NAME_ASC,
        PRODUCT_ARRANGEMENT,
    }

    companion object {
        const val NUM_HEADERS = 3
        const val DISPLAY_NAME_ROW_INDEX_V1 = 0
        const val REQUIRED_OPTIONAL_ROW_INDEX_V1 = 1
        const val IDENTIFIER_ROW_INDEX_V1 = 2
        const val IDENTIFIER_ROW_INDEX_V2 = 4

        const val IDENTIFIER_ROW_INDEX = IDENTIFIER_ROW_INDEX_V1
        const val REQUIRED_OPTIONAL_ROW_INDEX = REQUIRED_OPTIONAL_ROW_INDEX_V1
    }
}

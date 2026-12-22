package com.faire.catalogs.bulk_products.collection_bulk_add_products.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.brand_product_tags.persistence.queries.CatalogsBrandProductTagQueries
import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BulkProductInventoryCountSourceResolver
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy.NAME_ASC
import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer

private const val TAG_SEPARATOR = "; "
private const val MAX_SYNC_ROWS = 2_000
private const val PRODUCT_TYPE_COLUMN_WIDTH = 30
private const val TAGS_COLUMN_WIDTH = 50
private val INSTRUCTION_STEP_KEYS = listOf(
    "product_based_collections.bulk_add_products_export.instructions.step_1",
    "product_based_collections.bulk_add_products_export.instructions.step_2",
    "product_based_collections.bulk_add_products_export.instructions.step_3",
)
private val TEMPLATE_INSTRUCTION_STEP_KEYS = listOf(
    "product_based_collections.bulk_add_template.instructions.step_1",
    "product_based_collections.bulk_add_template.instructions.step_2",
)

private class CollectionBulkAddProductsRow(
    val sku: String?,
    val productName: String?,
    val productType: String?,
    val tags: String,
)

/**
 * Writes the brand's catalog for bulk adding products to a product-based collection as an xlsx workbook with an
 * Instructions sheet, a Products sheet listing one row per published, for-sale product sorted by name with the first
 * SKU among its for-sale options, and the empty Template sheet from [CollectionBulkAddSheetBuilder] the brand fills in
 * and uploads. The Products sheet has the Template sheet's hidden column identifier row under its headers, so whole
 * columns copied into the Template sheet keep its identifier row. [writeTemplate] writes the Instructions and Template
 * sheets only.
 */
@Singleton
internal class CollectionBulkAddProductsWriter @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val stringTranslator: StringTranslator,
    private val sheetNames: BulkUploaderSheetNames,
    private val bulkProductInventoryCountSourceResolver: BulkProductInventoryCountSourceResolver,
    private val sheetBuilder: CollectionBulkAddSheetBuilder,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) {
    /** Returns [CollectionBulkAddProductsExport.TooLarge] when the brand has more than [maxRows] products. */
    fun write(
        brandToken: Token<BRAND>,
        maxRows: Int = MAX_SYNC_ROWS,
        batchSize: Int = ProductQueries.maxNumbersOfTokensPerQuery(),
    ): CollectionBulkAddProductsExport {
        val isTooLarge = transactor.callReplicaReadOnly { session ->
            ProductQueries.hasMorePublishedForSaleProductsThan(session, brandToken, maxRows)
        }
        if (isTooLarge) {
            return CollectionBulkAddProductsExport.TooLarge
        }
        val productNames = transactor.callReplicaReadOnly { session ->
            ProductQueries.findPublishedForSaleProductNamesByBrandTokenOrderedByName(session, brandToken)
        }.map { it.productToken to it.name }
        val rows = productNames.chunked(batchSize).flatMap { buildRows(it) }
        return CollectionBulkAddProductsExport.Generated(writeWorkbook(brandToken, rows))
    }

    fun writeTemplate(brandToken: Token<BRAND>): ByteArray {
        val templateSheetName = templateSheetName(brandToken)
        return writeSheets(
            listOf(
                sheetBuilder.instructionsSheet(
                    stepKeys = TEMPLATE_INSTRUCTION_STEP_KEYS,
                    sheetNamesByPlaceholder = mapOf("templateSheet" to templateSheetName),
                ),
                sheetBuilder.templateSheet(templateSheetName),
            ),
        )
    }

    fun writePartition(
        exportFilters: ExportProductFilters,
        partition: Partition,
        pageSize: Int = ProductQueries.maxNumbersOfTokensPerQuery(),
    ): ByteArray {
        val rows = generateSequence(0) { it + 1 }
            .map { pageNumber -> findProductNames(exportFilters, partition, pageNumber, pageSize) }
            .takeWhile { it.isNotEmpty() }
            .flatMap { buildRows(it) }
            .toList()
        return writeWorkbook(exportFilters.brandToken, rows)
    }

    private fun findProductNames(
        exportFilters: ExportProductFilters,
        partition: Partition,
        pageNumber: Int,
        pageSize: Int,
    ): List<Pair<Token<PRODUCT>, String>> {
        return transactor.callReplicaReadOnly { session ->
            BrandCatalogExportQueries.findProducts(
                session = session,
                exportFilters = exportFilters,
                inventoryCountSource = bulkProductInventoryCountSourceResolver.resolveInSession(
                    session = session,
                    brandToken = exportFilters.brandToken,
                ),
                partition = partition,
                sortBy = NAME_ASC,
                pageNumber = pageNumber,
                pageSize = pageSize,
            ).map { it.token to it.name }
        }
    }

    private fun writeWorkbook(brandToken: Token<BRAND>, rows: List<CollectionBulkAddProductsRow>): ByteArray {
        val productsSheetName = sheetNames.products()
        val templateSheetName = templateSheetName(brandToken)
        return writeSheets(
            listOf(
                sheetBuilder.instructionsSheet(
                    stepKeys = INSTRUCTION_STEP_KEYS,
                    sheetNamesByPlaceholder = mapOf("productsSheet" to productsSheetName, "templateSheet" to templateSheetName),
                ),
                productsSheet(productsSheetName, rows),
                sheetBuilder.templateSheet(templateSheetName),
            ),
        )
    }

    private fun templateSheetName(brandToken: Token<BRAND>): String =
        sheetBuilder.templateSheetName(brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken))

    private fun writeSheets(sheets: List<WritableSheet>): ByteArray {
        val buffer = Buffer()
        StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(sheets = sheets, outputStream = buffer.outputStream())
        return buffer.readByteArray()
    }

    private fun productsSheet(name: String, rows: List<CollectionBulkAddProductsRow>): WritableSheet {
        val columns = listOf(
            sheetBuilder.skuColumn<CollectionBulkAddProductsRow>(writeFunction = { it.sku }),
            sheetBuilder.productNameColumn<CollectionBulkAddProductsRow>(writeFunction = { it.productName }),
            ReadOnlyStringColumn<CollectionBulkAddProductsRow>(
                columnIndex = 2,
                displayName = stringTranslator.get(
                    "product_based_collections.bulk_add_products_export.columns.product_type_read_only_header",
                ),
                identifier = CollectionBulkAddProductsColumnIdentifier.PRODUCT_TYPE,
                width = PRODUCT_TYPE_COLUMN_WIDTH,
                writeFunction = { it.productType },
            ),
            ReadOnlyStringColumn<CollectionBulkAddProductsRow>(
                columnIndex = 3,
                displayName = stringTranslator.get(
                    "product_based_collections.bulk_add_products_export.columns.tags_read_only_header",
                ),
                identifier = CollectionBulkAddProductsColumnIdentifier.TAGS,
                width = TAGS_COLUMN_WIDTH,
                writeFunction = { it.tags },
            ),
        )
        val dataRows = rows.mapIndexed { index, row ->
            WritableRow(rowNumber = index + 3, cells = columns.map { it.write(row) })
        }
        return WritableSheet(
            name = name,
            rows = listOf(sheetBuilder.headerRow(columns), sheetBuilder.identifierRow(columns)) + dataRows,
            configuration = SheetConfiguration(
                numHeaderRows = 2,
                columnDefinitions = columns,
                hiddenRowIndices = listOf(CollectionBulkAddSheetBuilder.COLUMN_IDENTIFIER_ROW_INDEX),
            ),
        )
    }

    private fun buildRows(productNames: List<Pair<Token<PRODUCT>, String>>): List<CollectionBulkAddProductsRow> {
        val productTokens = productNames.map { (productToken, _) -> productToken }
        val productsByToken = wireCache.getProductsByTokens(productTokens)
        val tagNamesByProductToken = transactor.callReplicaReadOnly { session ->
            CatalogsBrandProductTagQueries.findAssociatedBrandProductTagsForProducts(session, productTokens)
                .mapValues { (_, tags) -> tags.map { it.name } }
        }

        return productNames.mapNotNull { (productToken, productName) ->
            val product = productsByToken[productToken] ?: return@mapNotNull null
            val forSaleOptions = product.options.filter { it.isForSale() }
            if (forSaleOptions.isEmpty()) return@mapNotNull null

            CollectionBulkAddProductsRow(
                sku = forSaleOptions.firstNotNullOfOrNull { option -> option.brandCode?.takeIf { it.isNotBlank() } },
                productName = productName,
                productType = product.taxonomyType?.name,
                tags = tagNamesByProductToken[productToken].orEmpty().joinToString(TAG_SEPARATOR),
            )
        }
    }

    private fun ProductOption.isForSale(): Boolean =
        lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.FOR_SALE
}

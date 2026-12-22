package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBoundsFetcher
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.RowChunkConverter
import com.faire.catalogs.bulk_products.service.ValidatedRowChunk
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.cache.WireAdapter
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PRODUCT_TOKEN_NOT_FOR_BRAND_ERROR = "xlsx_bulk_uploader.error.product_token_not_for_brand"
private const val PRODUCT_TOKEN_FROM_ANOTHER_SHOP_ERROR = "xlsx_bulk_uploader.error.product_token_from_another_shop"

@Singleton
internal class BulkProductsRowChunkConverter @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val productToProductOrOptionDataConverter: ProductToProductOrOptionDataConverter,
    private val inventoryQuantityReader: InventoryQuantityReader,
    private val customLeadTimeBoundsFetcher: CustomLeadTimeBoundsFetcher,
) : RowChunkConverter {

    override fun toProductOrOptionDataRowChunks(
        validatedRowChunks: List<ValidatedRowChunk>,
        brandToken: Token<BRAND>,
        logger: ImportLogger,
    ): List<ProductOrOptionDataRowChunk> {
        return validatedRowChunks.mapNotNull { validatedRowChunk ->
            toProductOrOptionDataRowChunk(
                validatedRowChunk,
                brandToken,
                logger,
            )
        }
    }

    private fun toProductOrOptionDataRowChunk(
        validatedRowChunk: ValidatedRowChunk,
        brandToken: Token<BRAND>,
        logger: ImportLogger,
    ): ProductOrOptionDataRowChunk? {
        if (validatedRowChunk.rows.isEmpty()) return null

        // Run decorators to get values provided in the spreadsheet. The resulting ProductOrOptionData maybe incomplete
        // if the sheet is missing any optional columns
        val baseProductOrOptionData = ProductOrOptionData(brandToken = brandToken)
        val partialProductOrOptionDataRows = validatedRowChunk.map { productRow ->
            var productOrOptionData = baseProductOrOptionData.copy()
            for (cell in productRow.cells) {
                productOrOptionData = cell.decorate(productOrOptionData)
            }
            ProductOrOptionDataRow(productRow.rowNumber, productOrOptionData, rowGroupHasErrors = false)
        }

        // Chunks with no product token create a new product, therefore there is no need to fill in
        // existing product/option data for the chunk
        val productTokenString = partialProductOrOptionDataRows.first().productOrOptionData.token
        if (productTokenString.isNullOrBlank()) {
            return ProductOrOptionDataRowChunk(validatedRowChunk.key, partialProductOrOptionDataRows)
        }

        // toTokenOrNull (not toToken): the Product Token is user-entered, and building a Token from a
        // malformed value logs a spurious ERROR that trips the invalid-token monitor (FD-341524).
        val productToken = productTokenString.toTokenOrNull<PRODUCT>()
            ?: return logTokenErrorForAllRows(
                logger,
                partialProductOrOptionDataRows,
                tokenNotForBrandError(productTokenString),
            )
        val existingProduct = maybeGetExistingProduct(productToken = productToken, brandToken = brandToken)
            ?: return logTokenErrorForAllRows(
                logger,
                partialProductOrOptionDataRows,
                tokenNotInBrandError(productToken, productTokenString),
            )

        val product = existingProduct.product
        val brandManagedOnHandQuantities = existingProduct.brandManagedOnHandQuantities

        val fullProductOrOptionDataRows = partialProductOrOptionDataRows.zip(validatedRowChunk)
            .map { (productOrOptionDataRow, productRow) ->
                // Try to find existing option that matches option values in this row
                val partialProductOrOptionData = productOrOptionDataRow.productOrOptionData
                val option = product.options.singleOrNull { it.key() == partialProductOrOptionData.key() }
                var existingProductAndOptionData = if (option == null) {
                    productToProductOrOptionDataConverter.convertProduct(
                        product = product,
                        customLeadTime = existingProduct.customLeadTime,
                    )
                } else {
                    productToProductOrOptionDataConverter.convertProductWithOptions(
                        product = product,
                        option = option,
                        brandManagedOnHandQuantity = brandManagedOnHandQuantities[option.token?.toToken()],
                        customLeadTime = existingProduct.customLeadTime,
                    )
                }

                // Now run decorators a second time so we can overwrite existing values with those provided in the sheet.
                // This way, we don't have to differentiate between a missing column and a blank cell.
                for (cell in productRow.cells) {
                    existingProductAndOptionData = cell.decorate(existingProductAndOptionData)
                }

                // Update the row's productOrOptionData
                productOrOptionDataRow.copy(productOrOptionData = existingProductAndOptionData)
            }

        return ProductOrOptionDataRowChunk(validatedRowChunk.key, fullProductOrOptionDataRows)
    }

    private fun maybeGetExistingProduct(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): ExistingProduct? {
        // Check if provided product token exists for the brand
        val (product, customLeadTime, inventoryQuantitiesByOptionToken) = transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.singleOrNullByTokenAndBrand(
                session,
                productToken = productToken,
                brandToken = brandToken,
                includeDeleted = true, // deleted products are handled in ProductLevelDataValidator
            ) ?: return@callReplicaReadOnly null
            val customLeadTime = customLeadTimeBoundsFetcher.findByProductTokens(
                session = session,
                productTokens = setOf(productToken),
            )[productToken]
            val optionInventoryKeys = dbProduct.optionsIncludingDeleted
                .mapTo(mutableSetOf()) { OptionInventoryKey(productToken, it.token) }
            val brandManagedOnHandQuantities = inventoryQuantityReader
                .getQuantitiesForKeysInSession(session, optionInventoryKeys)
                .entries
                .associate { (key, quantities) -> key.optionToken to quantities.onHand }
            Triple(wireAdapter.toWire(dbProduct), customLeadTime, brandManagedOnHandQuantities)
        } ?: return null

        return ExistingProduct(
            product = product,
            brandManagedOnHandQuantities = inventoryQuantitiesByOptionToken,
            customLeadTime = customLeadTime,
        )
    }

    private fun tokenNotForBrandError(productTokenString: String): BulkImportError =
        stringTranslator.getError(PRODUCT_TOKEN_NOT_FOR_BRAND_ERROR, productTokenString)

    private fun tokenNotInBrandError(productToken: Token<PRODUCT>, productTokenString: String): BulkImportError {
        val belongsToAnotherBrand = transactor.callReplicaReadOnly { session ->
            ProductQueries.existsWithToken(session, productToken)
        }
        if (!belongsToAnotherBrand) return tokenNotForBrandError(productTokenString)
        return stringTranslator.getError(
            PRODUCT_TOKEN_FROM_ANOTHER_SHOP_ERROR,
            mapOf("productToken" to productTokenString),
        )
    }

    private fun logTokenErrorForAllRows(
        logger: ImportLogger,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        error: BulkImportError,
    ): ProductOrOptionDataRowChunk? {
        // Null out the product tokens since they're invalid
        val redactedProductOrOptionDataRows = productOrOptionDataRows.map { productOrOptionDataRow ->
            productOrOptionDataRow.copy(productOrOptionData = productOrOptionDataRow.productOrOptionData.copy(token = null))
        }

        logger.logRowErrors(redactedProductOrOptionDataRows, error)

        return null
    }

    private data class ExistingProduct(
        val product: Product,
        val brandManagedOnHandQuantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        val customLeadTime: CustomLeadTimeBounds?,
    )
}

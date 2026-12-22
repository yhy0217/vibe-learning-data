@file:TagProductArea(ProductArea.CORE_COLLECTIONS)

package com.faire.catalogs.bulk_products.bulk_add_products_match.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.product_based_collections.queries.ProductBasedCollectionItemQueries
import com.faire.catalogs.persistence.product_based_collections.queries.ProductBasedCollectionQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.mapToSet
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isForSale
import com.faire.persistence.Transactor
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.IdentifierType
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.MatchedProduct
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError.ErrorType
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The SKU and Product name cells of a row that did not match exactly one product. An uploaded row keeps its own cells.
 * A pasted value goes in the Product name cell when it was resolved as a product name, and in the SKU cell otherwise.
 */
internal data class BulkAddFailedRow(val sku: String?, val productName: String?, val error: ErrorType)

/** [failedRows] has one entry per row that did not match exactly one product, in row order. */
internal class BulkAddProductsMatch(
    val response: MatchProductBasedCollectionBulkAddResponse,
    val failedRows: List<BulkAddFailedRow>,
)

/**
 * Matches SKUs and product names to the brand's published, for-sale products with a for-sale option. SKUs match
 * exactly and product names match ignoring case and surrounding whitespace.
 */
@Singleton
internal class BulkAddProductsMatcher @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val bulkAddCollectionProductConverter: BulkAddCollectionProductConverter,
) {
    fun match(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>?,
        rows: List<BulkAddRow>,
    ): BulkAddProductsMatch {
        val productTokensInCollection = collectionToken?.let { findProductTokensInCollection(brandToken, it) }.orEmpty()
        val candidates = findCandidates(brandToken, rows)
        val results = rows.map { candidates.resolve(it) }
        val matchedResults = results.filterIsInstance<RowResult.Matched>()
        val errorResults = results.filterIsInstance<RowResult.Error>()
        val (alreadyInCollection, toAdd) = matchedResults
            .groupBy { it.productToken }
            .entries
            .partition { (productToken, _) -> productToken in productTokensInCollection }

        val response = MatchProductBasedCollectionBulkAddResponse(
            productsToAdd = toMatchedProducts(brandToken, toAdd, candidates.products),
            productsAlreadyInCollection = toMatchedProducts(brandToken, alreadyInCollection, candidates.products),
            rowErrors = toRowErrors(errorResults, candidates.products),
            matchedRowCount = matchedResults.size,
            collectionItemCount = productTokensInCollection.size,
        )
        return BulkAddProductsMatch(
            response = response,
            failedRows = errorResults.map { it.toFailedRow() },
        )
    }

    private fun RowResult.Error.toFailedRow(): BulkAddFailedRow {
        if (row.identifierType != null) {
            return BulkAddFailedRow(sku = row.sku, productName = row.productName, error = error)
        }
        return when (identifierType) {
            IdentifierType.PRODUCT_NAME -> BulkAddFailedRow(sku = null, productName = identifier, error = error)
            IdentifierType.SKU, IdentifierType.IDENTIFIER_TYPE_UNKNOWN, null ->
                BulkAddFailedRow(sku = identifier, productName = null, error = error)
        }
    }

    private fun toMatchedProducts(
        brandToken: Token<BRAND>,
        resultsByProductToken: List<Map.Entry<Token<PRODUCT>, List<RowResult.Matched>>>,
        products: Map<Token<PRODUCT>, Product>,
    ): List<MatchedProduct> {
        val collectionProducts = bulkAddCollectionProductConverter.convert(
            brandToken = brandToken,
            products = resultsByProductToken.map { (productToken, _) -> products.getValue(productToken) },
        )
        return resultsByProductToken.zip(collectionProducts) { (_, productResults), collectionProduct ->
            MatchedProduct(
                product = collectionProduct,
                matchedIdentifiers = productResults.map { it.identifier }.distinct(),
                rowCount = productResults.size,
            )
        }
    }

    private fun findProductTokensInCollection(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ): Set<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            val collectionBrandToken = ProductBasedCollectionQueries.findBrandTokenByToken(session, collectionToken)
            if (collectionBrandToken != brandToken) throw notFound(collectionToken)
            ProductBasedCollectionItemQueries.findProductTokensByCollectionToken(session, collectionToken)
        }
    }

    private fun findCandidates(brandToken: Token<BRAND>, rows: List<BulkAddRow>): Candidates {
        val skus = rows.filter { it.identifierType != IdentifierType.PRODUCT_NAME }.mapToSet { it.identifier }
        val productTokensBySku: Map<String, Set<Token<PRODUCT>>> = if (skus.isEmpty()) {
            mapOf()
        } else {
            transactor.callReplicaReadOnly { session ->
                ProductOptionQueries.findPublishedForSaleProductTokensByBrandCodes(session, brandToken, skus)
            }
        }

        val nameKeys = rows
            .filter { row ->
                row.identifierType == IdentifierType.PRODUCT_NAME ||
                    (row.identifierType == null && row.identifier !in productTokensBySku)
            }
            .mapToSet { it.identifier.toNameKey() }
        val productTokensByName = findProductTokensByNames(brandToken, nameKeys)

        val candidateProductTokens = productTokensBySku.values.flatten().toSet() + productTokensByName.values.flatten()
        val products: Map<Token<PRODUCT>, Product> = if (candidateProductTokens.isEmpty()) {
            mapOf()
        } else {
            wireCache.getProductsByTokens(candidateProductTokens)
                .filterValues { product -> product.options.any { it.isForSale() } }
        }

        return Candidates(
            productTokensBySku = productTokensBySku.mapValues { (_, tokens) -> tokens.filter { it in products } },
            productTokensByName = productTokensByName.mapValues { (_, tokens) -> tokens.filter { it in products } },
            products = products,
        )
    }

    private fun findProductTokensByNames(
        brandToken: Token<BRAND>,
        nameKeys: Set<String>,
    ): Map<String, List<Token<PRODUCT>>> {
        if (nameKeys.isEmpty()) return mapOf()

        val productNamesAndTokens = transactor.callReplicaReadOnly { session ->
            ProductQueries.findPublishedForSaleProductTokensByNamesIgnoreCase(session, brandToken, nameKeys)
        }
        return productNamesAndTokens
            .groupBy(keySelector = { (name, _) -> name.toNameKey() }, valueTransform = { (_, token) -> token })
            .filterKeys { it in nameKeys }
    }

    private fun toRowErrors(errors: List<RowResult.Error>, products: Map<Token<PRODUCT>, Product>): List<RowError> {
        return errors.groupBy { Triple(it.identifier, it.identifierType, it.error) }
            .values
            .map { identifierErrors ->
                val error = identifierErrors.first()
                RowError(
                    identifier = error.identifier,
                    identifierType = error.identifierType,
                    error = error.error,
                    matchedProductNames = error.matchedProductTokens.mapNotNull { products[it]?.name },
                    rowCount = identifierErrors.size,
                )
            }
    }

    private class Candidates(
        val productTokensBySku: Map<String, List<Token<PRODUCT>>>,
        val productTokensByName: Map<String, List<Token<PRODUCT>>>,
        val products: Map<Token<PRODUCT>, Product>,
    ) {
        fun resolve(row: BulkAddRow): RowResult {
            val bySku = productTokensBySku[row.identifier].orEmpty()
            val byName = productTokensByName[row.identifier.toNameKey()].orEmpty()
            val identifierType = row.identifierType ?: when {
                bySku.isNotEmpty() -> IdentifierType.SKU
                byName.isNotEmpty() -> IdentifierType.PRODUCT_NAME
                else -> null
            }
            val productTokens = when (identifierType) {
                IdentifierType.SKU -> bySku
                IdentifierType.PRODUCT_NAME -> byName
                IdentifierType.IDENTIFIER_TYPE_UNKNOWN, null -> listOf()
            }
            return toResult(row, identifierType, productTokens)
        }

        private fun toResult(
            row: BulkAddRow,
            identifierType: IdentifierType?,
            productTokens: List<Token<PRODUCT>>,
        ): RowResult = when (productTokens.size) {
            0 -> RowResult.Error(
                row = row,
                identifier = row.identifier,
                identifierType = identifierType,
                error = ErrorType.NO_MATCH,
                matchedProductTokens = listOf(),
            )
            1 -> RowResult.Matched(identifier = row.identifier, productToken = productTokens.single())
            else -> RowResult.Error(
                row = row,
                identifier = row.identifier,
                identifierType = identifierType,
                error = ErrorType.MATCHED_MULTIPLE_PRODUCTS,
                matchedProductTokens = productTokens,
            )
        }
    }

    private sealed interface RowResult {
        data class Matched(val identifier: String, val productToken: Token<PRODUCT>) : RowResult

        data class Error(
            val row: BulkAddRow,
            val identifier: String,
            val identifierType: IdentifierType?,
            val error: ErrorType,
            val matchedProductTokens: List<Token<PRODUCT>>,
        ) : RowResult
    }
}

private fun String.toNameKey(): String = trim().lowercase()

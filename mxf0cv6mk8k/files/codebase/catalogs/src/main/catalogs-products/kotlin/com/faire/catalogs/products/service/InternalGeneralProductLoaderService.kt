package com.faire.catalogs.products.service

import com.faire.api.requireRequest
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.shop_integration.persistence.queries.ProductsPaginationQueries
import com.faire.catalogs.products.shop_integration.service.CatalogsBrandProductStablePagination
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.fromJson
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Instant
import java.util.Base64

private const val DEFAULT_PAGE_SIZE = 50
private const val MAX_PAGE_SIZE = 250
private const val MAX_PRODUCT_TOKENS = 100

/**
 * Service to load product data from the catalogs DB.
 *
 * Differs from the [ProductReadService] in that this service does not enhance
 * the product data with additional information only required by 1P clients. Instead, it
 * returns the data unmodified.
 */
@Singleton
internal class InternalGeneralProductLoaderService @Inject constructor(
    private val gson: Gson,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {

    fun listProducts(
        queryParams: ValidatedQueryParameters,
    ): Pair<List<Product>, String?> {
        return transactor.callPrimaryReadOnly { session ->
            val queryResultWithNextPageInfo = getProductsForBrandByUpdatedAtWithStablePagination(
                session = session,
                brandToken = queryParams.brandToken,
                limit = queryParams.pageSize,
                updatedAtMin = queryParams.updatedAtMin ?: DateTime(Instant.EPOCH.toEpochMilli()),
                updatedAtMinToken = queryParams.productTokenMin,
                sku = null,
                productTokens = queryParams.productTokens,
                includeDeleted = false,
            )
            // We pull the relevant information from the cursor and then encode it alongside the rest of
            // the query parameters so that the client can request the next page.

            wireAdapter.toWire(queryResultWithNextPageInfo.products) to
                queryResultWithNextPageInfo.nextPageInfo?.let {
                    queryParams.copyWithNextPageInfo(it).encodeToPageToken(gson)
                }
        }
    }

    /**
     * Query parameters provided by the client to be used to fetch products.
     * Use [ValidatedQueryParameters.fromRequest] or [decodeQueryParamsFromPageToken] to instantiate this class so that
     * basic sanity checks are applied to prevent large and/or long-running transactions.
     */
    data class ValidatedQueryParameters(
        val brandToken: Token<BRAND>,
        val pageSize: Int,
        // Empty set means no filtering by product tokens.
        val productTokens: Set<Token<PRODUCT>>,
        val updatedAtMin: DateTime?,
        val productTokenMin: Token<PRODUCT>?,
    ) {
        /**
         * Return a copy of the current query parameters with the next page information embedded. This can then be
         * serialized to return to the client.
         */
        fun copyWithNextPageInfo(nextPageInfo: NextPageInfo?): ValidatedQueryParameters {
            if (nextPageInfo == null) {
                return this
            }
            return this.copy(
                updatedAtMin = nextPageInfo.updatedAtMin,
                productTokenMin = nextPageInfo.updatedAtMinToken,
            )
        }

        /**
         * Encode the query parameters to a page token that can be sent to the client and used to request the next page.
         */
        fun encodeToPageToken(gson: Gson): String {
            return Base64.getEncoder().encodeToString(gson.toJson(this).toByteArray(Charsets.UTF_8))
        }

        companion object {
            fun fromRequest(
                brandToken: Token<BRAND>,
                pageSize: Int?,
                productTokens: Set<Token<PRODUCT>>,
            ): ValidatedQueryParameters {
                requireRequest(productTokens.size <= MAX_PRODUCT_TOKENS) {
                    "too many product tokens were specified"
                }
                return ValidatedQueryParameters(
                    brandToken = brandToken,
                    pageSize = pageSize?.coerceIn(1, MAX_PAGE_SIZE) ?: DEFAULT_PAGE_SIZE,
                    productTokens = productTokens,
                    updatedAtMin = null,
                    productTokenMin = null,
                )
            }
        }
    }

    /**
     * Decode and instantiate the query parameters from a page token that was sent by the client.
     * Does basic defensive validation to ensure that even a tampered token can't consume too many resources.
     */
    fun decodeQueryParamsFromPageToken(pageToken: String): ValidatedQueryParameters {
        val initialDecode = gson.fromJson<ValidatedQueryParameters>(
            Base64.getDecoder().decode(pageToken).toString(Charsets.UTF_8),
        )
        requireRequest(initialDecode.productTokens.size <= MAX_PRODUCT_TOKENS) {
            "too many product tokens were specified"
        }
        return initialDecode.copy(
            pageSize = initialDecode.pageSize.coerceIn(1, MAX_PAGE_SIZE),
        )
    }

    private fun getProductsForBrandByUpdatedAtWithStablePagination(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
        updatedAtMin: DateTime,
        updatedAtMinToken: Token<PRODUCT>?,
        sku: String?,
        includeDeleted: Boolean,
        productTokens: Set<Token<PRODUCT>>,
    ): ProductsWithNextPageInfo {
        val updatedAtMinId = updatedAtMinToken?.let {
            findProductIdByToken(session, it)
        }
        val resultWithCursor = ProductsPaginationQueries.getProductsForBrandByUpdatedAtWithStablePagination(
            session = session,
            brandToken = brandToken,
            limit = limit,
            updatedAtMin = updatedAtMin,
            updatedAtMinId = updatedAtMinId,
            sku = sku,
            includeDeleted = includeDeleted,
            productTokens = productTokens,
        )

        // This only runs in catalogs, and the catalogs queries object always returns the catalogs cursor type.
        @Suppress("UNCHECKED_CAST")
        val cursor = resultWithCursor.nextPageCursor as CatalogsBrandProductStablePagination.UpdatedAtCursor?

        return ProductsWithNextPageInfo(
            products = resultWithCursor.results,
            nextPageInfo = cursor?.let {
                NextPageInfo(
                    updatedAtMin = cursor.updatedAtMin,
                    updatedAtMinToken = cursor.updatedAtMinId.let { findProductTokenById(session, it) },
                )
            },
        )
    }

    /**
     * Cannot use the ProductQueries.findTokenById method because the product uses token as the hibernate id column.
     */
    private fun findProductTokenById(session: ReadSession, id: Id<DbCatalogProduct>): Token<PRODUCT> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
            addEq(product.id, id)
            project(product.token)
        }.uniqueResult()!!
    }

    /**
     * Cannot use the ProductQueries.findIdBytoken method because the product uses token as the hibernate id column.
     */
    private fun findProductIdByToken(session: ReadSession, token: Token<PRODUCT>): Id<DbCatalogProduct>? {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
            addEq(product.token, token)
            project(product.id)
        }.uniqueResult()
    }

    /**
     * A list of products and the associated information required to fetch the next page, if there is a next page.
     */
    data class ProductsWithNextPageInfo(
        val products: List<DbCatalogProduct>,
        val nextPageInfo: NextPageInfo?,
    )

    /**
     * Information necessary to indicate which page to fetch next. This is used to construct the next page token.
     */
    data class NextPageInfo(
        val updatedAtMin: DateTime,
        val updatedAtMinToken: Token<PRODUCT>,
    )
}

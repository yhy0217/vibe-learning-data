package com.faire.test.shop_integration.clients.catalogs

import com.faire.api.requireRequestNotNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalCreateProductResponse
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandResponse
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUnpublishProductResponse
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesResponse
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.TestGrpcCall
import com.faire.common.nullIfEmpty
import com.faire.common.test.ResettableFake
import com.faire.common.toIso8601
import com.faire.common.toToken
import com.faire.core.protos.toDateTimeFromIso8601OrThrow
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.retailers.internal_service.CreateInternalProductRequest
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.faire.retailers.internal_service.GetInternalProductsSortBy
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.UpdateInternalProductPricesRequest
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.BrandFaireInternalClient.Companion.DEFAULT_PAGE_SIZE
import com.faire.shop_integration.util.toInstantFromIso8601
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.squareup.wire.GrpcCall
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.requireRequest
import org.joda.time.DateTime
import java.time.Instant

/**
 * Fake implementation of CatalogsRPCServiceClient for integration tests.
 * Delegates to FakeBrandFaireInternalClient for product data while owning Catalogs-specific behavior.
 *
 * TODO(FD-304029): Move product storage (productsByBrand) from FakeBrandFaireInternalClient
 * TODO(FD-304029): Move other failure simulation fields (productCreationApiFailureException, etc.)
 */
@Singleton
internal class FakeCatalogsServiceClient @Inject internal constructor(
    private val fakeBrandFaireInternalClient: FakeBrandFaireInternalClient,
) : CatalogsRPCServiceClient by UnimplementedCatalogsRpcServiceClientForShopIntegration, ResettableFake {

    // Failure simulation - owned by this class
    var failGetProductsOnPageQueue: MutableList<Int?> = mutableListOf()

    override fun reset() {
        failGetProductsOnPageQueue = mutableListOf()
    }

    override fun InternalGetProductsForBrand(): GrpcCall<InternalGetProductsForBrandRequest, InternalGetProductsForBrandResponse> {
        return fakeGrpc(::handleInternalGetProductsForBrand)
    }

    override fun InternalCreateProduct(): GrpcCall<InternalCreateProductRequest, InternalCreateProductResponse> {
        return fakeGrpc(::handleInternalCreateProduct)
    }

    override fun InternalUnpublishProduct(): GrpcCall<InternalUnpublishProductRequest, InternalUnpublishProductResponse> {
        return fakeGrpc { request ->
            val productToken = request.productToken ?: error("productToken is required")
            fakeBrandFaireInternalClient.unpublishProduct(productToken)
            InternalUnpublishProductResponse()
        }
    }

    override fun DeleteProduct(): GrpcCall<DeleteProductRequest, DeleteProductResponse> {
        return fakeGrpc { request ->
            val productToken = request.productToken ?: error("productToken is required")
            fakeBrandFaireInternalClient.softDeleteProductByToken(productToken.toToken())
            DeleteProductResponse()
        }
    }

    override fun UpdateProduct(): GrpcCall<UpdateProductRequest, UpdateProductResponse> {
        return fakeGrpc { request ->
            requireRequestNotNull(request.source) { "source is required" }
            // Delegate to FakeBrandFaireInternalClient which already has createVariant implementation
            fakeBrandFaireInternalClient.updateProduct(request)
        }
    }

    override fun InternalUpdateProductOptionPrices():
        GrpcCall<InternalUpdateProductOptionPricesRequest, InternalUpdateProductOptionPricesResponse> {
        return fakeGrpc { request ->
            val productToken = requireRequestNotNull(request.productToken) { "productToken is required" }
            val convertedOptionPrices = request.optionPrices.mapValues { (_, priceUpdate) ->
                UpdateInternalProductPricesRequest.InternalProductOptionPricesUpdate(
                    prices = priceUpdate.prices,
                )
            }
            // Delegate to FakeBrandFaireInternalClient temporarily to allow tests to pass without changes.
            val response = fakeBrandFaireInternalClient.updateProductPrices(
                productToken = productToken.toToken<PRODUCT>(),
                updateInternalProductPricesRequest = UpdateInternalProductPricesRequest(
                    optionPrices = convertedOptionPrices,
                ),
            )
            InternalUpdateProductOptionPricesResponse(
                product = response.product,
            )
        }
    }

    override fun InternalFetchEntityEventPayload(): GrpcCall<FetchEntitiesRequest, FetchEntitiesResponse> {
        return fakeGrpc(fakeBrandFaireInternalClient::fetchEntityEventPayload)
    }

    private fun handleInternalGetProductsForBrand(
        request: InternalGetProductsForBrandRequest,
    ): InternalGetProductsForBrandResponse {
        val brandToken = request.brandToken ?: error("brandToken is required")
        val cursor = buildProductCursor(
            cursorString = request.cursor,
            limit = request.limit,
            sortBy = request.sortBy?.toGetInternalProductsSortBy(),
            updatedAtMin = request.updatedAtMin?.toIso8601(),
            productTokens = request.productTokens.toSet(),
            includeDeleted = request.includeDeleted,
        )

        // Check if this page should fail (for testing error handling)
        if (failGetProductsOnPageQueue.isNotEmpty()) {
            val failGetProductsOnPage = failGetProductsOnPageQueue[0]
            if (failGetProductsOnPage != null && failGetProductsOnPage == cursor.page) {
                failGetProductsOnPageQueue.removeAt(0)
                throw ApiFailureException(
                    ApiFailure(
                        requestMethod = "GET",
                        message = "requested failure",
                        reason = ApiFailureReason.NETWORK_ERROR,
                    ),
                )
            } else if (failGetProductsOnPage == null) {
                failGetProductsOnPageQueue.removeAt(0)
            }
        }

        val allProducts = fakeBrandFaireInternalClient.getAllProducts(
            requestedBrandToken = brandToken,
            includeDeleted = cursor.includeDeleted,
        )

        val filteredAndSortedProducts = filterAndSortProducts(allProducts, cursor)

        val products = filteredAndSortedProducts
            .drop((cursor.page - 1) * cursor.limit)
            .take(cursor.limit)

        return InternalGetProductsForBrandResponse(
            products = products,
            nextPageCursor = if (products.isNotEmpty()) cursor.nextCursor().toCursorString() else null,
        )
    }

    private fun handleInternalCreateProduct(
        request: InternalCreateProductRequest,
    ): InternalCreateProductResponse {
        // Delegate to the existing FakeBrandFaireInternalClient for product creation. This will be inlined when removed.
        val response = fakeBrandFaireInternalClient.internalCreateProduct(
            CreateInternalProductRequest(
                brandToken = request.brandToken,
                product = request.product,
            ),
        )

        return InternalCreateProductResponse(
            product = response.product,
        )
    }

    /**
     * Builds a ProductCursor from request parameters, either from a cursor string or from
     * individual pagination parameters.
     */
    private fun buildProductCursor(
        cursorString: String?,
        limit: Int?,
        sortBy: GetInternalProductsSortBy?,
        updatedAtMin: String?,
        productTokens: Set<String>,
        includeDeleted: Boolean?,
    ): ProductCursor {
        return if (cursorString.isNullOrBlank()) { // If cursor is null, we're looking for the First page
            require(sortBy == null || sortBy == GetInternalProductsSortBy.UPDATED_AT) {
                "this api does not support CREATED_AT pagination"
            }
            require(limit in 10..250) { "limit must be between 10 and 250" }

            ProductCursor(
                page = 1,
                limit = limit ?: DEFAULT_PAGE_SIZE.toInt(),
                sortBy = sortBy ?: GetInternalProductsSortBy.UPDATED_AT,
                updatedAtMin = updatedAtMin?.toDateTimeFromIso8601OrThrow(),
                productTokens = productTokens,
                includeDeleted = includeDeleted ?: false,
            )
        } else {
            requireRequest(limit == null) { "limit must not be provided if cursor is provided" }
            requireRequest(updatedAtMin == null) { "updated_at_min must not be provided if cursor is provided" }
            requireRequest(sortBy == null) { "sort_by must not be provided if cursor is provided" }
            requireRequest(productTokens.isEmpty()) { "product_tokens must not be provided if cursor is provided" }
            requireRequest(includeDeleted == null) { "include_deleted must not be provided if cursor is provided" }

            ProductCursor.fromString(cursorString)
        }
    }

    /**
     * Filters and sorts products based on cursor criteria.
     *
     * Filters products by:
     * - Updated time (if specified in cursor)
     * - Lifecycle state (excludes soft-deleted unless includeDeleted is true)
     * - Product tokens (if specified in cursor)
     *
     * Sorts products by either updatedAt or createdAt based on cursor.sortBy.
     */
    private fun filterAndSortProducts(
        products: List<InternalProduct>,
        cursor: ProductCursor,
    ): List<InternalProduct> {
        val updateAtInstant = cursor.updatedAtMin?.toIso8601()?.toInstantFromIso8601()

        return products
            .filter { product ->
                (updateAtInstant == null || Instant.ofEpochMilli(product.updatedAt!!) >= updateAtInstant)
                    && (cursor.includeDeleted || product.lifecycleState != LifecycleState.SOFT_DELETED)
                    && (cursor.productTokens.isNullOrEmpty() || product.token in cursor.productTokens)
            }
            .sortedBy { product -> product.updatedAt }
    }
}

private fun <REQ : Message<REQ, *>, RES : Message<RES, *>> fakeGrpc(
    handler: (request: REQ) -> RES,
): GrpcCall<REQ, RES> = TestGrpcCall.makeGrpcCall(handler)

private fun InternalGetProductsForBrandRequest.SortBy.toGetInternalProductsSortBy():
    GetInternalProductsSortBy {
    return when (this) {
        InternalGetProductsForBrandRequest.SortBy.SORT_BY_UNKNOWN ->
            error("invalid SortBy")
        InternalGetProductsForBrandRequest.SortBy.UPDATED_AT ->
            GetInternalProductsSortBy.UPDATED_AT
        InternalGetProductsForBrandRequest.SortBy.CREATED_AT ->
            error("CREATED_AT pagination is deprecated and unsupported")
    }
}

private data class ProductCursor(
    val page: Int,
    val limit: Int,
    val sortBy: GetInternalProductsSortBy,
    val updatedAtMin: DateTime?,
    val productTokens: Set<String>?,
    val includeDeleted: Boolean,
) {
    fun toCursorString(): String {
        return "$page," +
            "$limit," +
            "${sortBy.value}," +
            "${updatedAtMin?.toIso8601() ?: ""}," +
            "${productTokens?.joinToString(separator = ":") ?: ""}," +
            "$includeDeleted"
    }

    fun nextCursor(): ProductCursor = copy(page = page + 1)

    companion object {
        fun fromString(inputString: String): ProductCursor {
            val split = inputString.split(",")
            return ProductCursor(
                page = split[0].toInt(),
                limit = split[1].toInt(),
                sortBy = GetInternalProductsSortBy.fromValue(split[2].toInt())!!,
                updatedAtMin = split[3].nullIfEmpty()?.toDateTimeFromIso8601OrThrow(),
                productTokens = split[4]
                    .nullIfEmpty()
                    ?.split(":")
                    ?.toSet(),
                includeDeleted = split[5].toBoolean(),
            )
        }
    }
}

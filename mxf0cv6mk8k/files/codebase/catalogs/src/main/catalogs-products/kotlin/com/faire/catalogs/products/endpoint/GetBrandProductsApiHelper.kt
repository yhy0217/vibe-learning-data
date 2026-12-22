package com.faire.catalogs.products.endpoint

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.brand.BrandOverrideLocaleKeyProvider
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.persistence.queries.CatalogProductOptionGmvQueries
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsAfterRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductSelection
import com.faire.catalogs.products.service.GetBrandProductsApiMetadataSetter
import com.faire.catalogs.products.service.ProductSignalsBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product.filters_extensions.BrandProductFiltersValidator
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsRequest.KeysetCursor
import com.faire.proto.product.GetBrandProductsRequest.KeysetCursor.SortValue
import com.faire.proto.product.GetBrandProductsResponse
import com.faire.proto.product.GetBrandProductsResponse.OptionLocationOnHand
import com.faire.proto.product.ProductSelection
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val KEYSET_SORT_SIZE = 3

/**
 * Helper class for implementing product search APIs.
 */
@Singleton
class GetBrandProductsApiHelper @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductsSearchService: BrandProductsSearchService,
    private val brandOverrideLocaleKeyProvider: BrandOverrideLocaleKeyProvider,
    private val metadataSetter: GetBrandProductsApiMetadataSetter,
    private val transactor: Transactor,
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader,
) {
    fun getBrandProducts(request: GetBrandProductsRequest): GetBrandProductsResponse {
        val brandToken = resolveBrandToken(request.brandToken)
        addRequestMetadata(
            brandToken = brandToken,
            requestSource = request.requestSource ?: GetBrandProductsRequest.RequestSource.BRAND_PORTAL_WEB,
        )

        val pageNumber = request.paginationData?.pageNumber ?: DEFAULT_PRODUCT_PAGE_NUMBER
        val pageSize = request.paginationData?.pageSize ?: DEFAULT_PRODUCT_PAGE_SIZE
        val sortBy = request.sortBy ?: GetBrandProductsRequest.SortBy.A_TO_Z

        val overrideLocaleKey =
            brandOverrideLocaleKeyProvider.getOverrideLocaleKey(brandToken, request.overrideLanguage)
        requireRequest(request.productTokens.size <= MAX_FILTER_PRODUCT_TOKENS) {
            "productTokens must not contain more than $MAX_FILTER_PRODUCT_TOKENS tokens"
        }
        val internalProductFilters = buildInternalProductFilters(request.productFilters).copy(
            productTokens = request.productTokens.mapToSet { it.toToken<PRODUCT>() },
            selection = request.selection?.let { buildInternalProductSelection(it) },
        )

        val keysetCursor = request.keysetCursor
        requireRequest(keysetCursor != null || request.includeOnHandInventory != true) {
            "includeOnHandInventory is only supported when keysetCursor is set"
        }
        requireRequest(keysetCursor != null || sortBy != GetBrandProductsRequest.SortBy.PRODUCT_ARRANGEMENT) {
            "sortBy PRODUCT_ARRANGEMENT is only supported when keysetCursor is set"
        }
        if (keysetCursor != null) {
            requireRequest(
                sortBy == GetBrandProductsRequest.SortBy.A_TO_Z ||
                    sortBy == GetBrandProductsRequest.SortBy.PRODUCT_ARRANGEMENT,
            ) {
                "keysetCursor is only supported with sortBy A_TO_Z or PRODUCT_ARRANGEMENT"
            }
            requireRequest(pageSize in 1..MAX_KEYSET_PAGE_SIZE) {
                "pageSize must be between 1 and $MAX_KEYSET_PAGE_SIZE when keysetCursor is set"
            }
            requireRequest(keysetCursor.sortValues.isEmpty() || keysetCursor.matchesKeysetSort(sortBy)) {
                "keysetCursor must be empty or hold the sort values of a previous page with the same sortBy"
            }
            return getBrandProductsAfter(
                request = request,
                productsRequest = GetProductsAfterRequest(
                    brandToken = brandToken,
                    pageSize = pageSize.toInt(),
                    sortBy = sortBy,
                    productFilters = internalProductFilters,
                    overrideLocaleKey = overrideLocaleKey,
                    searchAfter = keysetCursor.toSearchAfter(),
                ),
            )
        }

        val getProductsResult = brandProductsSearchService.getProducts(
            GetProductsRequest(
                brandToken = brandToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
                sortBy = sortBy,
                overrideLocaleKey = overrideLocaleKey,
                productFilters = internalProductFilters,
            ),
        )

        val productTokensInResult = getProductsResult.products
            .mapNotNullToSet { it.token?.toToken<PRODUCT>() }
        val tokensForGmvLookup = getProductsResult.signalsByProductToken.keys + productTokensInResult
        val gmv30dByToken = if (tokensForGmvLookup.isEmpty()) {
            mapOf()
        } else {
            transactor.callPrimaryReadOnly { session ->
                CatalogProductOptionGmvQueries.sumGmv30dByProductTokens(session, tokensForGmvLookup)
            }
        }
        val signalsByProductToken = ProductSignalsBuilder.build(
            indexedSignalsByToken = getProductsResult.signalsByProductToken,
            gmv30dByToken = gmv30dByToken,
        )

        val pageCount = (getProductsResult.totalResults + pageSize - 1) / pageSize

        val nextRequest = if (pageNumber < pageCount) {
            request.copy(paginationData = RequestPaginationData(pageNumber + 1, pageSize))
        } else {
            null
        }

        return GetBrandProductsResponse(
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = pageCount,
                totalResults = getProductsResult.totalResults,
            ),
            nextRequest = nextRequest,
            products = getProductsResult.products,
            totalResultsByState = getProductsResult.totalResultsByInventoryState.mapKeys { it.key.toString() },
            productViewColumnFilterOptions = getProductsResult.productViewColumnFilterOptions,
            shouldDisplayBestsellersFilter = getProductsResult.shouldDisplayBestsellersFilter,
            signalsByProductToken = signalsByProductToken,
        )
    }

    internal fun resolveBrandToken(requestBrandToken: String?): Token<BRAND> {
        val userSession = sessionDataProvider.getOrThrow()
        return if ((userSession.isAdmin || userSession.isMakerEditor) && !userSession.isImpersonatingOrDelegating) {
            requestBrandToken?.toToken()
                ?: userSession.brandOrEditAsBrandToken
                ?: throw badRequest("Non impersonator requires BrandToken!")
        } else {
            userSession.brandOrEditAsBrandToken ?: throw unauthorized()
        }
    }

    private fun getBrandProductsAfter(
        request: GetBrandProductsRequest,
        productsRequest: GetProductsAfterRequest,
    ): GetBrandProductsResponse {
        val result = brandProductsSearchService.getProductsAfter(productsRequest)
        val optionLocationOnHands = if (request.includeOnHandInventory == true) {
            getOptionLocationOnHands(productsRequest.brandToken, result.products)
        } else {
            listOf()
        }

        return GetBrandProductsResponse(
            paginationData = PaginationData(pageSize = productsRequest.pageSize.toLong()),
            nextRequest = result.nextSearchAfter?.let { request.copy(keysetCursor = it.toKeysetCursor()) },
            products = result.products,
            optionLocationOnHands = optionLocationOnHands,
        )
    }

    private fun getOptionLocationOnHands(
        brandToken: Token<BRAND>,
        products: List<Product>,
    ): List<OptionLocationOnHand> {
        val productOptionTokens = products.asSequence()
            .flatMap { it.options }
            .mapNotNullToSet { it.token?.toToken<PRODUCT_OPTION>() }
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }

        val quantitiesByLocation = transactor.callReplicaReadOnly { session ->
            inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(
                session = session,
                brandToken = brandToken,
                productOptionTokens = productOptionTokens,
            )
        }
        return quantitiesByLocation.flatMap { location ->
            location.quantitiesByOption.map { (productOptionToken, quantities) ->
                OptionLocationOnHand(
                    productOptionToken = productOptionToken.id,
                    inventoryLocationToken = location.inventoryLocationToken?.id,
                    managedBy = location.managedBy?.toWire(),
                    onHandUnits = quantities.onHand.getQuantityOrNull(),
                )
            }
        }
    }

    private fun buildInternalProductFilters(
        brandProductsFilterRequest: BrandProductsFilterRequest?,
    ): BrandProductsSearchService.InternalProductFilters {
        val filters = BrandProductsSearchService.InternalProductFilters.fromBrandProductsFilterRequest(
            brandProductsFilterRequest = brandProductsFilterRequest,
        )
        val validationResult = BrandProductFiltersValidator.validate(filters.brandProductFilters)
        requireRequest(validationResult.valid) { validationResult.validationFailureMessage ?: "Invalid product filters" }
        return filters
    }

    internal fun buildInternalProductSelection(selection: ProductSelection): InternalProductSelection {
        requireRequest(selection.groups.isNotEmpty() || selection.includedProductTokens.isNotEmpty()) {
            "selection must have at least one group or included product"
        }
        requireRequest(selection.groups.size <= MAX_SELECTION_GROUPS) {
            "selection must not have more than $MAX_SELECTION_GROUPS groups"
        }
        requireRequest(
            selection.includedProductTokens.size <= MAX_FILTER_PRODUCT_TOKENS &&
                selection.excludedProductTokens.size <= MAX_FILTER_PRODUCT_TOKENS,
        ) {
            "selection must not include or exclude more than $MAX_FILTER_PRODUCT_TOKENS products"
        }
        return InternalProductSelection(
            groups = selection.groups.map { buildInternalProductFilters(it) },
            includedProductTokens = selection.includedProductTokens.mapToSet { it.toToken<PRODUCT>() },
            excludedProductTokens = selection.excludedProductTokens.mapToSet { it.toToken<PRODUCT>() },
        )
    }

    private fun addRequestMetadata(
        brandToken: Token<BRAND>,
        requestSource: GetBrandProductsRequest.RequestSource,
    ) {
        metadataSetter.setMetadata(
            brandCatalogSize = brandProductsSearchService.getBrandCatalogSize(brandToken),
            requestSource = requestSource,
        )
    }

    companion object {
        const val DEFAULT_PRODUCT_PAGE_NUMBER = 1L
        const val DEFAULT_PRODUCT_PAGE_SIZE = 20L
        const val MAX_KEYSET_PAGE_SIZE = 1_000L
        const val MAX_FILTER_PRODUCT_TOKENS = 10_000
        const val MAX_SELECTION_GROUPS = 20
    }
}

private fun InventoryLocationManagedBy.toWire(): OptionLocationOnHand.ManagedBy = when (this) {
    InventoryLocationManagedBy.BRAND -> OptionLocationOnHand.ManagedBy.BRAND
    InventoryLocationManagedBy.FAIRE -> OptionLocationOnHand.ManagedBy.FAIRE
}

private fun KeysetCursor.matchesKeysetSort(sortBy: GetBrandProductsRequest.SortBy): Boolean {
    if (sortValues.size != KEYSET_SORT_SIZE) return false
    return when (sortBy) {
        // (name, createdAt, productToken)
        GetBrandProductsRequest.SortBy.A_TO_Z ->
            sortValues[0].stringValue != null && sortValues[1].longValue != null && sortValues[2].stringValue != null
        // (makerRelativePosition, name, productToken)
        GetBrandProductsRequest.SortBy.PRODUCT_ARRANGEMENT ->
            sortValues[0].longValue != null && sortValues[1].stringValue != null && sortValues[2].stringValue != null
        else -> false
    }
}

private fun KeysetCursor.toSearchAfter(): List<FieldValue> = sortValues.map { sortValue ->
    sortValue.stringValue?.let { FieldValue.of(it) } ?: FieldValue.of(checkNotNull(sortValue.longValue))
}

private fun List<FieldValue>.toKeysetCursor(): KeysetCursor = KeysetCursor(
    sortValues = map { fieldValue ->
        when {
            fieldValue.isString -> SortValue(stringValue = fieldValue.stringValue())
            fieldValue.isLong -> SortValue(longValue = fieldValue.longValue())
            else -> error("Unsupported keyset sort value kind ${fieldValue._kind()}")
        }
    },
)

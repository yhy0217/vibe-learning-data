@file:TagProductArea(ProductArea.TRANSLATIONS)

package com.faire.catalogs

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.DataUpdateStrategy
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.capabilities.CapabilitiesClient
import com.faire.catalogs.prepack.service.PrepackManager
import com.faire.catalogs.prepack.service.PrepackRequestValidator
import com.faire.catalogs.products.endpoint.FindEligibleProductApiHelper
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSearchFilter
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksResponse
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksResponse
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsResponse
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fromProto
import com.faire.core.session.SessionDataProvider
import com.faire.localization.Localizer
import com.faire.persistence.Transactor
import com.faire.product.ProductBrandOwnershipResult
import com.faire.product.ProductCreationSource
import com.faire.product.ProductOwnershipChecker
import com.faire.product.toValidatedProductCreationSource
import com.faire.products.ProductDetailConverter
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.settings.LocalizationDataSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Adapter class that executes catalogs service actions as local procedures.
 *
 * This class is used within the catalogs service to provide direct access to product operations
 * without going through RPC calls.
 */
@Singleton
class CatalogsCRUDApiHelper @Inject internal constructor(
    private val productWriteService: ProductWriteService,
    private val transactor: Transactor,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val prepackManager: PrepackManager,
    private val prepackRequestValidator: PrepackRequestValidator,
    private val brandProductsSearchService: BrandProductsSearchService,
    private val productDetailConverter: ProductDetailConverter,
    private val findEligibleProductApiHelper: FindEligibleProductApiHelper,
    private val productLocalizer: Localizer<Product>,
    private val settings: Settings,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
) {
    fun createProduct(request: CreateProductRequest): CreateProductResponse {
        throwErrorIfInTransaction()

        val productUpdate = requireRequestNotNull(request.product) { "product" }
        val source = requireRequestNotNull(request.source) { "source" }
        requireRequestNotNull(source.createdWith) { "source.createdWith" }

        val result = productWriteService.createProductWithResult(
            product = productUpdate,
            source = ProductCreationSource.fromProto(source),
        )

        return CreateProductResponse(product = localize(result.product, result.wireResult))
    }

    fun updateProduct(request: UpdateProductRequest): UpdateProductResponse {
        throwErrorIfInTransaction()

        val productUpdate = validateUpdateProductRequest(request)

        val result = productWriteService.updateProductWithResult(
            product = productUpdate,
            source = ProductCreationSource.fromProto(request.source!!),
            pricesStrategy = request.pricesUpdateStrategy.toDataUpdateStrategy(),
            taxonomyTypeSourceStatus = request.taxonomyTypeSourceStatus,
        )

        return UpdateProductResponse(product = localize(result.product, result.wireResult))
    }

    fun deleteProduct(request: DeleteProductRequest): DeleteProductResponse {
        throwErrorIfInTransaction()
        productLifecycleStateService.deleteProduct(
            request.productToken!!.toValidatedToken(),
            request.changeSource?.toValidatedProductCreationSource(),
        )
        return DeleteProductResponse()
    }

    fun internalBulkCreatePrepacks(
        request: InternalBulkCreatePrepacksRequest,
    ): InternalBulkCreatePrepacksResponse {
        throwErrorIfInTransaction()
        return InternalBulkCreatePrepacksResponse(prepacks = prepackManager.bulkCreatePrepacks(request.prepacks))
    }

    fun internalBulkUpdatePrepacks(
        request: InternalBulkUpdatePrepacksRequest,
    ): InternalBulkUpdatePrepacksResponse {
        throwErrorIfInTransaction()
        prepackRequestValidator.validateInternalBulkUpdatePrepacksRequest(request)
        return InternalBulkUpdatePrepacksResponse(prepacks = prepackManager.bulkUpdatePrepacks(request.prepacks))
    }

    fun searchEligibleProducts(
        request: InternalSearchEligibleProductsRequest,
    ): InternalSearchEligibleProductsResponse {
        throwErrorIfInTransaction()
        // We have a lot of hard-coded values here because brandProductsSearchService.searchEligibleProducts is used
        // by several endpoints. One of them, /search-eligible has evolved into a monster that requires 16 parameters.
        // Here, we don't need all of them, thus the hard coded default values.
        val selectabilityFilter = request.selectabilityFilter?.toSearchService() ?: ProductSelectabilityFilter.DEFAULT
        val res = brandProductsSearchService.searchEligibleProducts(
            brandToken = request.brandToken!!.toToken(),
            pageNumber = request.pageNumber!!.toInt(),
            pageSize = request.pageSize!!.toInt(),
            query = request.query,
            prefixMatchSkuOnly = request.prefixMatchSkuOnly ?: false,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = request.returnUnselectableProducts ?: true,
            // Hard-coded default values:
            enableOptionLevelFiltering = false,
            searchFilter = ProductSearchFilter.DEFAULT,
            sortBy = null,
            mergePrePacksIntoOptions = false,
        )

        val productDetails = res.results
            .asSequence()
            .map { product ->
                productDetailConverter.productToProductSearchResult(
                    product = product,
                    preorderFilter = selectabilityFilter.preorderFilter,
                    shippingWindow = selectabilityFilter.shippingWindow,
                    excludeNotForSaleProducts = selectabilityFilter.excludeNotForSaleProducts,
                    query = request.query,
                )
            }
            .filter { it.optionDetails.isNotEmpty() }
            .toList()

        return InternalSearchEligibleProductsResponse(products = productDetails, totalCount = res.totalCount)
    }

    fun findEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse {
        throwErrorIfInTransaction()
        return findEligibleProductApiHelper.findEligibleProduct(request)
    }

    /**
     * Localizes [product] a second time, after the write commits. The first pass ran inside the write transaction,
     * before the Dynamo translations of the written text were populated, so it can return the previous translation.
     * The second pass reads them from the lookahead cache, so the response carries the text that was just saved.
     */
    private fun localize(product: Product, wireResult: WireResult<Product>): Product {
        if (!settings.get(LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION)) return product
        if (wireResult !is WireResult.DynamoLocalized) return product
        val index = wireResult.localizationIndex ?: return product
        return productLocalizer.migratingLocalize(
            dbLocalized = product,
            raw = wireResult.nonLocalized,
            index = index,
        )
    }

    private fun throwErrorIfInTransaction() {
        check(!transactor.inTransaction()) { "This will become an RPC, do not call it inside a transaction" }
    }

    private fun validateUpdateProductRequest(request: UpdateProductRequest): BrandProductUpdate {
        requireRequestNotNull(request.product) {
            "Product must be provided for update"
        }

        requireRequestNotNullOrEmpty(request.product?.token) {
            "Product token must be provided for update"
        }

        requireRequestNotNullOrEmpty(request.product?.brandToken) {
            "Brand token must be provided for BrandProductUpdate messages."
        }

        requireRequestNotNull(request.source?.createdWith) {
            "Source createdWith must be provided for update"
        }

        val product = request.product!!
        val productToken = product.token!!.toToken<PRODUCT>()
        val brandToken = product.brandToken!!.toToken<BRAND>()

        val sessionData = sessionDataProvider.get()
        if (sessionData != null &&
            !sessionData.isUserOf(brandToken) &&
            !sessionData.isServiceAccount &&
            !capabilitiesClient.isFaireWorker(sessionData)
        ) {
            throw notFound(productToken.toString())
        }

        requireRequest(
            productOwnershipChecker.isProductOwnedByBrand(
                productToken = productToken,
                brandToken = brandToken,
            ) == ProductBrandOwnershipResult.OWNED_BY_BRAND,
        ) { "Product $productToken does not belong to the brand" }

        val existingOptionTokens = product.options.mapNotNullTo(mutableSetOf()) { it.token?.toToken<PRODUCT_OPTION>() }
        if (existingOptionTokens.isNotEmpty()) {
            requireRequest(
                productOwnershipChecker.optionsBelongToProduct(productToken, existingOptionTokens),
            ) { "Options do not belong to product $productToken" }
        }

        return product
    }
}

private fun UpdateProductRequest.PriceUpdateStrategy?.toDataUpdateStrategy(): DataUpdateStrategy {
    return if (this == null) {
        DataUpdateStrategy.MERGE
    } else {
        DataUpdateStrategy.valueOf(name)
    }
}

private fun InternalSearchEligibleProductsRequest.SelectabilityFilter.toSearchService(): ProductSelectabilityFilter {
    return ProductSelectabilityFilter(
        excludeNotForSaleProducts =
        excludeNotForSaleProducts ?: ProductSelectabilityFilter.DEFAULT.excludeNotForSaleProducts,
        preorderFilter = preorderFilter ?: ProductSelectabilityFilter.DEFAULT.preorderFilter,
        shippingWindow = shippingWindow?.fromProto(),
    )
}

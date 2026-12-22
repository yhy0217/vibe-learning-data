package com.faire.fulfillment

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateResponse
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
import com.faire.catalogs.proto.GetProductFaireCategoryPathsRequest
import com.faire.catalogs.proto.GetProductFaireCategoryPathsResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksResponse
import com.faire.catalogs.proto.InternalBulkDeletePrepacksRequest
import com.faire.catalogs.proto.InternalBulkDeletePrepacksResponse
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksResponse
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalCreateProductResponse
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionRequest
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionResponse
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandResponse
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsResponse
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUnpublishProductResponse
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesResponse
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.catalogs.proto.PatchProductVariantOptionSetsRequest
import com.faire.catalogs.proto.PatchProductVariantOptionSetsResponse
import com.faire.catalogs.proto.ResetCategoryTreeNodeProductLinksRequest
import com.faire.catalogs.proto.ResetCategoryTreeNodeProductLinksResponse
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcResponse
import com.faire.catalogs.proto.SetProductGeoRestrictionsRequest
import com.faire.catalogs.proto.SetProductGeoRestrictionsResponse
import com.faire.catalogs.proto.SetProductTagsRequest
import com.faire.catalogs.proto.SetProductTagsResponse
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.test.ResettableFake
import com.faire.product.ProductCreationSource
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.proto.products.RemoveProductImageRequest
import com.faire.proto.products.RemoveProductImageResponse
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

/**
 * Minimal [CatalogsServiceClient] for fulfillment integration tests: records [listProducts] calls
 * and returns configured list / fulfillment preference responses.
 */
@Singleton
internal class FulfillmentTestCatalogsServiceClient(
    private val initialListProductsResponse: ListProductsResponse,
    private val initialPreferencesResponse: GetProductFulfillmentPreferencesResponse = GetProductFulfillmentPreferencesResponse(
        fulfillmentPreferencesByOptionToken = mapOf(),
    ),
) : CatalogsServiceClient, ResettableFake {
    @Inject constructor() : this(initialListProductsResponse = ListProductsResponse())

    var listProductsResponse: ListProductsResponse = initialListProductsResponse

    var preferencesResponse: GetProductFulfillmentPreferencesResponse = initialPreferencesResponse

    var owningBrandsResponse: InternalGetOwningBrandsResponse = InternalGetOwningBrandsResponse()

    var listProductsCallCount: Int = 0
        private set

    val updateProductRequests = mutableListOf<UpdateProductRequest>()

    override fun reset() {
        listProductsResponse = initialListProductsResponse
        preferencesResponse = initialPreferencesResponse
        owningBrandsResponse = InternalGetOwningBrandsResponse()
        resetListProductsCallCount()
        resetUpdateProductRequests()
    }

    fun resetListProductsCallCount() {
        listProductsCallCount = 0
    }

    fun resetUpdateProductRequests() {
        updateProductRequests.clear()
    }

    override fun listProducts(request: ListProductsRequest): ListProductsResponse {
        listProductsCallCount++
        return listProductsResponse
    }

    override fun getProductOptionFulfillmentPreferences(
        request: GetProductFulfillmentPreferencesRequest,
    ): GetProductFulfillmentPreferencesResponse = preferencesResponse

    override fun createProduct(request: CreateProductRequest): CreateProductResponse = notImplemented()

    override fun updateProduct(request: UpdateProductRequest): UpdateProductResponse {
        updateProductRequests.add(request)
        val productUpdate = request.product
        val optionsMasked = productUpdate?.updateMask?.paths?.contains(BrandProductUpdate::options.name) == true
        if (productUpdate != null && optionsMasked) {
            listProductsResponse = listProductsResponse.copy(
                products = listProductsResponse.products.map { product ->
                    if (product.token != productUpdate.token) {
                        product
                    } else {
                        product.copy(
                            options = product.options.map { option ->
                                val optionUpdate = productUpdate.options.firstOrNull { it.token == option.token }
                                val maskedCaseMeasurements = optionUpdate?.takeIf {
                                    it.updateMask?.paths?.contains(
                                        BrandProductOptionUpdate::caseMeasurements.name,
                                    ) == true
                                }?.caseMeasurements
                                val maskedMeasurements = optionUpdate?.takeIf {
                                    it.updateMask?.paths?.contains(
                                        BrandProductOptionUpdate::measurements.name,
                                    ) == true
                                }?.measurements
                                option.copy(
                                    caseMeasurements = maskedCaseMeasurements ?: option.caseMeasurements,
                                    measurements = maskedMeasurements ?: option.measurements,
                                )
                            },
                        )
                    }
                },
            )
        }
        return UpdateProductResponse()
    }

    override fun setProductTags(request: SetProductTagsRequest): SetProductTagsResponse = notImplemented()

    override fun setProductGeoRestrictions(
        request: SetProductGeoRestrictionsRequest,
    ): SetProductGeoRestrictionsResponse = notImplemented()

    override fun deleteProduct(request: DeleteProductRequest): DeleteProductResponse = notImplemented()

    override fun removeProductImage(request: RemoveProductImageRequest): RemoveProductImageResponse = notImplemented()

    override fun patchProductVariantOptionSets(
        request: PatchProductVariantOptionSetsRequest,
    ): PatchProductVariantOptionSetsResponse = notImplemented()

    override fun resetCategoryTreeNodeProductLinks(
        request: ResetCategoryTreeNodeProductLinksRequest,
    ): ResetCategoryTreeNodeProductLinksResponse = notImplemented()

    override fun getProductVariationMapLocalizedData(
        request: InternalGetProductVariationLocalizedDataRequest,
    ): InternalGetProductVariationLocalizedDataResponse = notImplemented()

    override fun bulkUpdateProductsLifecycleState(
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse = notImplemented()

    override fun internalGetProductsForBrand(request: InternalGetProductsForBrandRequest): InternalGetProductsForBrandResponse =
        notImplemented()

    override fun internalCreateProduct(request: InternalCreateProductRequest): InternalCreateProductResponse = notImplemented()

    override fun internalUnpublishProduct(request: InternalUnpublishProductRequest): InternalUnpublishProductResponse =
        notImplemented()

    override fun internalUpdateProductOptionPrices(
        request: InternalUpdateProductOptionPricesRequest,
    ): InternalUpdateProductOptionPricesResponse = notImplemented()

    override fun getProductOptionsLocalizedData(
        request: InternalGetProductOptionsLocalizedDataRequest,
    ): InternalGetProductOptionsLocalizedDataResponse = notImplemented()

    override fun internalGetOwningBrands(
        request: InternalGetOwningBrandsRequest,
        timeout: Duration,
    ): InternalGetOwningBrandsResponse = owningBrandsResponse

    override fun getMispricingIssuesStats(
        request: GetMispricingIssuesStatsRequest,
        timeout: Duration,
    ): GetMispricingIssuesStatsResponse = notImplemented()

    override fun getProductFaireCategoryPaths(
        request: GetProductFaireCategoryPathsRequest,
    ): GetProductFaireCategoryPathsResponse = notImplemented()

    override fun internalBulkCreatePrepacks(request: InternalBulkCreatePrepacksRequest): InternalBulkCreatePrepacksResponse =
        notImplemented()

    override fun internalBulkUpdatePrepacks(request: InternalBulkUpdatePrepacksRequest): InternalBulkUpdatePrepacksResponse =
        notImplemented()

    override fun internalBulkDeletePrepacks(request: InternalBulkDeletePrepacksRequest): InternalBulkDeletePrepacksResponse =
        notImplemented()

    override fun searchEligibleProducts(request: InternalSearchEligibleProductsRequest): InternalSearchEligibleProductsResponse =
        notImplemented()

    override fun searchEligibleProductsExternal(request: SearchEligibleProductsRequest): SearchEligibleProductsResponse =
        notImplemented()

    override fun findEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse = notImplemented()

    override fun getPrepacks(request: GetPrepacksRequest): GetPrepacksResponse = notImplemented()

    override fun internalGetPotentiallyDeletedProductOption(
        request: InternalGetPotentiallyDeletedProductOptionRequest,
    ): InternalGetPotentiallyDeletedProductOptionResponse = notImplemented()

    override fun backorderProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Map<Token<PRODUCT_OPTION>, DateTime>,
        changeSource: ProductCreationSource?,
    ) {
    }

    override fun searchWebBridgeProducts(
        request: SearchWebBridgeProductsRpcRequest,
    ): SearchWebBridgeProductsRpcResponse = notImplemented()

    override fun discontinueProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Set<Token<PRODUCT_OPTION>>,
        changeSource: ProductCreationSource?,
    ) {
    }

    override fun getProductOptionFulfillmentStrategies(
        request: GetProductOptionFulfillmentStrategiesRequest,
    ): GetProductOptionFulfillmentStrategiesResponse = notImplemented()

    override fun updateProductOptionFulfillmentPreferences(
        request: UpdateProductFulfillmentPreferencesRequest,
    ): UpdateProductFulfillmentPreferencesResponse = notImplemented()

    override fun updateProductOptionFulfillmentStrategies(request: UpdateProductOptionFulfillmentStrategiesRequest) {
    }

    private fun notImplemented(): Nothing = error(
        "FulfillmentTestCatalogsServiceClient does not implement this operation (not needed for fulfillment integration tests)",
    )
}

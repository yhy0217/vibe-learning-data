package com.faire.catalogs.client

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
import com.faire.product.ProductCreationSource
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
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
import org.joda.time.DateTime
import java.time.Duration

/**
 * Represents the interface of S2S calls provided by the `catalogs` service. These methods are executed synchronously.
 */
interface CatalogsServiceClient {
    fun createProduct(request: CreateProductRequest): CreateProductResponse

    fun updateProduct(request: UpdateProductRequest): UpdateProductResponse

    fun setProductTags(request: SetProductTagsRequest): SetProductTagsResponse

    fun setProductGeoRestrictions(
        request: SetProductGeoRestrictionsRequest,
    ): SetProductGeoRestrictionsResponse

    fun deleteProduct(request: DeleteProductRequest): DeleteProductResponse

    fun removeProductImage(request: RemoveProductImageRequest): RemoveProductImageResponse

    fun patchProductVariantOptionSets(
        request: PatchProductVariantOptionSetsRequest,
    ): PatchProductVariantOptionSetsResponse

    fun resetCategoryTreeNodeProductLinks(
        request: ResetCategoryTreeNodeProductLinksRequest,
    ): ResetCategoryTreeNodeProductLinksResponse

    fun getProductVariationMapLocalizedData(
        request: InternalGetProductVariationLocalizedDataRequest,
    ): InternalGetProductVariationLocalizedDataResponse

    fun bulkUpdateProductsLifecycleState(
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse

    /**
     * Returns products for a given brand.
     *
     * Pagination is cursor-based. The cursor is just a serialized copy of the query params for the next page. So, it is
     * expected the first request contains filters and a limit and the next requests just use the cursor.
     */
    fun internalGetProductsForBrand(request: InternalGetProductsForBrandRequest): InternalGetProductsForBrandResponse

    fun internalCreateProduct(request: InternalCreateProductRequest): InternalCreateProductResponse

    fun internalUnpublishProduct(request: InternalUnpublishProductRequest): InternalUnpublishProductResponse

    fun internalUpdateProductOptionPrices(
        request: InternalUpdateProductOptionPricesRequest,
    ): InternalUpdateProductOptionPricesResponse

    fun getProductOptionsLocalizedData(
        request: InternalGetProductOptionsLocalizedDataRequest,
    ): InternalGetProductOptionsLocalizedDataResponse

    fun internalGetOwningBrands(
        request: InternalGetOwningBrandsRequest,
        timeout: Duration,
    ): InternalGetOwningBrandsResponse

    fun internalBulkCreatePrepacks(request: InternalBulkCreatePrepacksRequest): InternalBulkCreatePrepacksResponse

    fun internalBulkUpdatePrepacks(request: InternalBulkUpdatePrepacksRequest): InternalBulkUpdatePrepacksResponse

    fun internalBulkDeletePrepacks(request: InternalBulkDeletePrepacksRequest): InternalBulkDeletePrepacksResponse

    fun searchEligibleProducts(request: InternalSearchEligibleProductsRequest): InternalSearchEligibleProductsResponse

    fun searchEligibleProductsExternal(request: SearchEligibleProductsRequest): SearchEligibleProductsResponse

    fun findEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse

    fun listProducts(request: ListProductsRequest): ListProductsResponse

    fun getPrepacks(request: GetPrepacksRequest): GetPrepacksResponse

    fun internalGetPotentiallyDeletedProductOption(
        request: InternalGetPotentiallyDeletedProductOptionRequest,
    ): InternalGetPotentiallyDeletedProductOptionResponse

    fun backorderProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Map<Token<PRODUCT_OPTION>, DateTime>,
        changeSource: ProductCreationSource? = null,
    )

    fun searchWebBridgeProducts(
        request: SearchWebBridgeProductsRpcRequest,
    ): SearchWebBridgeProductsRpcResponse

    fun discontinueProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Set<Token<PRODUCT_OPTION>>,
        changeSource: ProductCreationSource? = null,
    )

    fun getProductOptionFulfillmentStrategies(
        request: GetProductOptionFulfillmentStrategiesRequest,
    ): GetProductOptionFulfillmentStrategiesResponse

    fun getProductOptionFulfillmentPreferences(
        request: GetProductFulfillmentPreferencesRequest,
    ): GetProductFulfillmentPreferencesResponse

    fun updateProductOptionFulfillmentPreferences(
        request: UpdateProductFulfillmentPreferencesRequest,
    ): UpdateProductFulfillmentPreferencesResponse

    fun updateProductOptionFulfillmentStrategies(
        request: UpdateProductOptionFulfillmentStrategiesRequest,
    )

    /**
     * Returns counts of `PENDING` and `REVIEW_REQUIRED` rows in
     * `product_universe_product_option_prices` for a brand within the configured lookback window.
     *
     * Throws on RPC failure; callers that need conservative behavior should handle the throw.
     */
    fun getMispricingIssuesStats(
        request: GetMispricingIssuesStatsRequest,
        timeout: Duration,
    ): GetMispricingIssuesStatsResponse

    /**
     * Returns the Faire category path (C1 > C2 > C3) for each requested product token in a single
     * batch RPC call.
     */
    fun getProductFaireCategoryPaths(
        request: GetProductFaireCategoryPathsRequest,
    ): GetProductFaireCategoryPathsResponse
}

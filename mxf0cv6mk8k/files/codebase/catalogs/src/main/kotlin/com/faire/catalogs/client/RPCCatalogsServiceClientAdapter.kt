package com.faire.catalogs.client

import com.faire.catalogs.client.events.BackorderProductOptionsEvent
import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateResponse
import com.faire.catalogs.proto.CatalogsRPCServiceClient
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
import com.faire.core.event.EventPublisher
import com.faire.core.http.executeCatching
import com.faire.core.http.safeExecute
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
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
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.CATALOGS_MIGRATION)

// TODO(FD-180026): make this class internal once the catalogs extraction is done
/**
 * Adapter for [CatalogsServiceClient] that uses [CatalogsRPCServiceClient] to make RPC calls to the catalogs service.
 */
@Singleton
class RPCCatalogsServiceClientAdapter @Inject internal constructor(
    private val catalogsRPCClient: CatalogsRPCServiceClient,
    private val eventPublisher: EventPublisher,
) : CatalogsServiceClient {
    override fun createProduct(request: CreateProductRequest): CreateProductResponse {
        return catalogsRPCClient.CreateProduct().executeCatching(
            request = request,
            timeout = Duration.ofMinutes(2),
        ).getOrThrow()
    }

    override fun updateProduct(request: UpdateProductRequest): UpdateProductResponse {
        return catalogsRPCClient.UpdateProduct().executeCatching(
            request = request,
            timeout = Duration.ofMinutes(2),
        ).getOrThrow()
    }

    override fun setProductTags(request: SetProductTagsRequest): SetProductTagsResponse {
        return catalogsRPCClient.SetProductTags().executeCatching(request).getOrThrow()
    }

    override fun setProductGeoRestrictions(
        request: SetProductGeoRestrictionsRequest,
    ): SetProductGeoRestrictionsResponse {
        return catalogsRPCClient.SetProductGeoRestrictions().executeCatching(request).getOrThrow()
    }

    override fun deleteProduct(request: DeleteProductRequest): DeleteProductResponse {
        return catalogsRPCClient.DeleteProduct().executeCatching(request).getOrThrow()
    }

    override fun removeProductImage(request: RemoveProductImageRequest): RemoveProductImageResponse {
        return catalogsRPCClient.RemoveProductImage().executeCatching(request).getOrThrow()
    }

    override fun patchProductVariantOptionSets(
        request: PatchProductVariantOptionSetsRequest,
    ): PatchProductVariantOptionSetsResponse {
        return catalogsRPCClient.PatchProductVariantOptionSets()
            .safeExecute(request = request, timeout = Duration.ofSeconds(5)) { r, e ->
                logger.error(e, "Could not patch variants for product: ${r.productToken}")
                throw e
            }
    }

    override fun resetCategoryTreeNodeProductLinks(
        request: ResetCategoryTreeNodeProductLinksRequest,
    ): ResetCategoryTreeNodeProductLinksResponse {
        return catalogsRPCClient.ResetCategoryTreeNodeProductLinks()
            .safeExecute(request = request, timeout = Duration.ofSeconds(5)) { r, e ->
                logger.error(e, "Could not link product, ${r.productToken}, to categories, ${r.categoryTreeNodeTokens}")
                throw e
            }
    }

    override fun getProductVariationMapLocalizedData(
        request: InternalGetProductVariationLocalizedDataRequest,
    ): InternalGetProductVariationLocalizedDataResponse {
        return catalogsRPCClient.GetProductVariationMapLocalizedData().executeCatching(request).getOrThrow()
    }

    override fun bulkUpdateProductsLifecycleState(
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse {
        return catalogsRPCClient.BulkUpdateProductsLifecycleState().executeCatching(request).getOrThrow()
    }

    override fun internalGetOwningBrands(
        request: InternalGetOwningBrandsRequest,
        timeout: Duration,
    ): InternalGetOwningBrandsResponse {
        return catalogsRPCClient.InternalGetOwningBrands().executeCatching(
            request = request,
            timeout = timeout,
        ).getOrThrow()
    }

    override fun internalGetProductsForBrand(
        request: InternalGetProductsForBrandRequest,
    ): InternalGetProductsForBrandResponse {
        return catalogsRPCClient.InternalGetProductsForBrand().executeCatching(request).getOrThrow()
    }

    override fun internalCreateProduct(request: InternalCreateProductRequest): InternalCreateProductResponse {
        return catalogsRPCClient.InternalCreateProduct().executeCatching(request).getOrThrow()
    }

    override fun internalUnpublishProduct(request: InternalUnpublishProductRequest): InternalUnpublishProductResponse {
        return catalogsRPCClient.InternalUnpublishProduct().executeCatching(request).getOrThrow()
    }

    override fun internalUpdateProductOptionPrices(
        request: InternalUpdateProductOptionPricesRequest,
    ): InternalUpdateProductOptionPricesResponse {
        return catalogsRPCClient.InternalUpdateProductOptionPrices().executeCatching(request).getOrThrow()
    }

    override fun getProductOptionsLocalizedData(
        request: InternalGetProductOptionsLocalizedDataRequest,
    ): InternalGetProductOptionsLocalizedDataResponse {
        return catalogsRPCClient.GetProductOptionsLocalizedData().executeCatching(request).getOrThrow()
    }

    override fun internalBulkCreatePrepacks(
        request: InternalBulkCreatePrepacksRequest,
    ): InternalBulkCreatePrepacksResponse {
        return catalogsRPCClient.InternalBulkCreatePrepacks().executeCatching(request).getOrThrow()
    }

    override fun internalBulkUpdatePrepacks(
        request: InternalBulkUpdatePrepacksRequest,
    ): InternalBulkUpdatePrepacksResponse {
        return catalogsRPCClient.InternalBulkUpdatePrepacks().executeCatching(request).getOrThrow()
    }

    override fun internalBulkDeletePrepacks(
        request: InternalBulkDeletePrepacksRequest,
    ): InternalBulkDeletePrepacksResponse {
        return catalogsRPCClient.InternalBulkDeletePrepacks().executeCatching(request).getOrThrow()
    }

    override fun searchEligibleProducts(
        request: InternalSearchEligibleProductsRequest,
    ): InternalSearchEligibleProductsResponse {
        return catalogsRPCClient.SearchEligibleProducts().executeCatching(request).getOrThrow()
    }

    override fun searchEligibleProductsExternal(
        request: SearchEligibleProductsRequest,
    ): SearchEligibleProductsResponse {
        return catalogsRPCClient.SearchEligibleProductsExternal().executeCatching(request).getOrThrow()
    }

    override fun findEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse {
        return catalogsRPCClient.FindEligibleProduct().executeCatching(request).getOrThrow()
    }

    override fun listProducts(request: ListProductsRequest): ListProductsResponse {
        return catalogsRPCClient.ListProducts().executeCatching(request).getOrThrow()
    }

    override fun getPrepacks(request: GetPrepacksRequest): GetPrepacksResponse {
        return catalogsRPCClient.GetPrepacks().executeCatching(request).getOrThrow()
    }

    override fun internalGetPotentiallyDeletedProductOption(
        request: InternalGetPotentiallyDeletedProductOptionRequest,
    ): InternalGetPotentiallyDeletedProductOptionResponse {
        return catalogsRPCClient.InternalGetPotentiallyDeletedProductOption().executeCatching(request).getOrThrow()
    }

    override fun searchWebBridgeProducts(
        request: SearchWebBridgeProductsRpcRequest,
    ): SearchWebBridgeProductsRpcResponse {
        return catalogsRPCClient.SearchWebBridgeProducts().executeCatching(request).getOrThrow()
    }

    override fun backorderProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Map<Token<PRODUCT_OPTION>, DateTime>,
        changeSource: ProductCreationSource?,
    ) {
        eventPublisher.publishAsync(
            BackorderProductOptionsEvent(brandToken, productToken, options, changeSource),
        )
    }

    override fun discontinueProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Set<Token<PRODUCT_OPTION>>,
        changeSource: ProductCreationSource?,
    ) {
        eventPublisher.publishAsync(
            DiscontinueProductOptionsEvent(brandToken, productToken, options, changeSource),
        )
    }

    override fun getProductOptionFulfillmentStrategies(
        request: GetProductOptionFulfillmentStrategiesRequest,
    ): GetProductOptionFulfillmentStrategiesResponse {
        return catalogsRPCClient.GetProductOptionFulfillmentStrategies().executeCatching(request).getOrThrow()
    }

    override fun getProductOptionFulfillmentPreferences(
        request: GetProductFulfillmentPreferencesRequest,
    ): GetProductFulfillmentPreferencesResponse {
        return catalogsRPCClient.GetProductOptionFulfillmentPreferences().executeCatching(request).getOrThrow()
    }

    override fun updateProductOptionFulfillmentPreferences(
        request: UpdateProductFulfillmentPreferencesRequest,
    ): UpdateProductFulfillmentPreferencesResponse {
        return catalogsRPCClient.UpdateProductOptionFulfillmentPreferences().executeCatching(request).getOrThrow()
    }

    override fun updateProductOptionFulfillmentStrategies(request: UpdateProductOptionFulfillmentStrategiesRequest) {
        catalogsRPCClient.UpdateProductOptionFulfillmentStrategies().executeCatching(request).getOrThrow()
    }

    override fun getMispricingIssuesStats(
        request: GetMispricingIssuesStatsRequest,
        timeout: Duration,
    ): GetMispricingIssuesStatsResponse {
        return catalogsRPCClient.GetMispricingIssuesStats().executeCatching(
            request = request,
            timeout = timeout,
        ).getOrThrow()
    }

    override fun getProductFaireCategoryPaths(
        request: GetProductFaireCategoryPathsRequest,
    ): GetProductFaireCategoryPathsResponse {
        return catalogsRPCClient.GetProductFaireCategoryPaths().executeCatching(request).getOrThrow()
    }
}

package com.faire.test.shop_integration.clients.catalogs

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
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryRequest
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryResponse
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsResponse
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUnpublishProductResponse
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesResponse
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumRequest
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumResponse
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
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesRequest
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesResponse
import com.faire.common.grpc.TestGrpcCall
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductRequest
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductResponse
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusRequest
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.proto.products.RemoveProductImageRequest
import com.faire.proto.products.RemoveProductImageResponse
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import com.squareup.wire.GrpcCall

/**
 * Default [CatalogsRPCServiceClient] implementation for [FakeCatalogsServiceClient] delegation.
 * Methods are implemented by [FakeCatalogsServiceClient]; this object only satisfies unimplemented RPCs.
 */
internal object UnimplementedCatalogsRpcServiceClientForShopIntegration : CatalogsRPCServiceClient {

    override fun CreateProduct(): GrpcCall<CreateProductRequest, CreateProductResponse> = unimplementedGrpc()

    override fun UpdateProduct(): GrpcCall<UpdateProductRequest, UpdateProductResponse> = unimplementedGrpc()

    override fun SetProductTags(): GrpcCall<SetProductTagsRequest, SetProductTagsResponse> = unimplementedGrpc()

    override fun SetProductGeoRestrictions():
        GrpcCall<SetProductGeoRestrictionsRequest, SetProductGeoRestrictionsResponse> = unimplementedGrpc()

    override fun PatchProductVariantOptionSets():
        GrpcCall<PatchProductVariantOptionSetsRequest, PatchProductVariantOptionSetsResponse> = unimplementedGrpc()

    override fun DeleteProduct(): GrpcCall<DeleteProductRequest, DeleteProductResponse> = unimplementedGrpc()

    override fun RemoveProductImage():
        GrpcCall<RemoveProductImageRequest, RemoveProductImageResponse> = unimplementedGrpc()

    override fun ResetCategoryTreeNodeProductLinks():
        GrpcCall<ResetCategoryTreeNodeProductLinksRequest, ResetCategoryTreeNodeProductLinksResponse> = unimplementedGrpc()

    override fun GetProductVariationMapLocalizedData():
        GrpcCall<InternalGetProductVariationLocalizedDataRequest, InternalGetProductVariationLocalizedDataResponse> =
        unimplementedGrpc()

    override fun BulkUpdateProductsLifecycleState():
        GrpcCall<BulkUpdateProductLifecycleStateRequest, BulkUpdateProductLifecycleStateResponse> = unimplementedGrpc()

    override fun InternalGetProductsForBrand():
        GrpcCall<InternalGetProductsForBrandRequest, InternalGetProductsForBrandResponse> = unimplementedGrpc()

    override fun GetPrepacks(): GrpcCall<GetPrepacksRequest, GetPrepacksResponse> = unimplementedGrpc()

    override fun InternalGetOwningBrands():
        GrpcCall<InternalGetOwningBrandsRequest, InternalGetOwningBrandsResponse> = unimplementedGrpc()

    override fun InternalCreateProduct():
        GrpcCall<InternalCreateProductRequest, InternalCreateProductResponse> = unimplementedGrpc()

    override fun InternalUnpublishProduct():
        GrpcCall<InternalUnpublishProductRequest, InternalUnpublishProductResponse> = unimplementedGrpc()

    override fun InternalUpdateProductOptionPrices():
        GrpcCall<InternalUpdateProductOptionPricesRequest, InternalUpdateProductOptionPricesResponse> = unimplementedGrpc()

    override fun GetProductOptionsLocalizedData():
        GrpcCall<InternalGetProductOptionsLocalizedDataRequest, InternalGetProductOptionsLocalizedDataResponse> =
        unimplementedGrpc()

    override fun InternalBulkCreatePrepacks():
        GrpcCall<InternalBulkCreatePrepacksRequest, InternalBulkCreatePrepacksResponse> = unimplementedGrpc()

    override fun InternalBulkUpdatePrepacks():
        GrpcCall<InternalBulkUpdatePrepacksRequest, InternalBulkUpdatePrepacksResponse> = unimplementedGrpc()

    override fun InternalBulkDeletePrepacks():
        GrpcCall<InternalBulkDeletePrepacksRequest, InternalBulkDeletePrepacksResponse> = unimplementedGrpc()

    override fun ListProducts(): GrpcCall<ListProductsRequest, ListProductsResponse> = unimplementedGrpc()

    override fun ListProductsExceedingOrderMinimum():
        GrpcCall<ListProductsExceedingOrderMinimumRequest, ListProductsExceedingOrderMinimumResponse> =
        unimplementedGrpc()

    override fun SearchEligibleProducts():
        GrpcCall<InternalSearchEligibleProductsRequest, InternalSearchEligibleProductsResponse> = unimplementedGrpc()

    override fun FindEligibleProduct(): GrpcCall<FindEligibleProductRequest, FindEligibleProductResponse> =
        unimplementedGrpc()

    override fun SearchEligibleProductsExternal():
        GrpcCall<SearchEligibleProductsRequest, SearchEligibleProductsResponse> = unimplementedGrpc()

    override fun InternalGetPotentiallyDeletedProductOption():
        GrpcCall<
            InternalGetPotentiallyDeletedProductOptionRequest,
            InternalGetPotentiallyDeletedProductOptionResponse,
            > = unimplementedGrpc()

    override fun InternalFetchEntityEventPayload(): GrpcCall<FetchEntitiesRequest, FetchEntitiesResponse> =
        unimplementedGrpc()

    override fun UpdateProductTaxonomyAttributeValues():
        GrpcCall<UpdateProductTaxonomyAttributeValuesRequest, UpdateProductTaxonomyAttributeValuesResponse> =
        unimplementedGrpc()

    override fun GetProductOptionFulfillmentStrategies():
        GrpcCall<GetProductOptionFulfillmentStrategiesRequest, GetProductOptionFulfillmentStrategiesResponse> =
        unimplementedGrpc()

    override fun GetProductOptionFulfillmentPreferences():
        GrpcCall<GetProductFulfillmentPreferencesRequest, GetProductFulfillmentPreferencesResponse> = unimplementedGrpc()

    override fun UpdateProductOptionFulfillmentPreferences():
        GrpcCall<UpdateProductFulfillmentPreferencesRequest, UpdateProductFulfillmentPreferencesResponse> =
        unimplementedGrpc()

    override fun UpdateProductOptionFulfillmentStrategies():
        GrpcCall<UpdateProductOptionFulfillmentStrategiesRequest, UpdateProductOptionFulfillmentStrategiesResponse> =
        unimplementedGrpc()

    override fun SearchWebBridgeProducts():
        GrpcCall<SearchWebBridgeProductsRpcRequest, SearchWebBridgeProductsRpcResponse> = unimplementedGrpc()

    override fun GetDescriptionGenerationStatus():
        GrpcCall<GetRecommendationGenerationStatusRequest, GetRecommendationGenerationStatusResponse> =
        unimplementedGrpc()

    override fun GetAppliedRecommendationsForProduct():
        GrpcCall<GetAppliedRecommendationsForProductRequest, GetAppliedRecommendationsForProductResponse> =
        unimplementedGrpc()

    override fun InternalMoveProductOptionsToMultiLocationInventory(): GrpcCall<
        InternalMoveProductOptionsToMultiLocationInventoryRequest,
        InternalMoveProductOptionsToMultiLocationInventoryResponse,
        > = unimplementedGrpc()

    override fun GetMispricingIssuesStats():
        GrpcCall<GetMispricingIssuesStatsRequest, GetMispricingIssuesStatsResponse> = unimplementedGrpc()

    override fun GetProductFaireCategoryPaths():
        GrpcCall<GetProductFaireCategoryPathsRequest, GetProductFaireCategoryPathsResponse> = unimplementedGrpc()

    private fun <REQ : Any, RES : Any> unimplementedGrpc(): GrpcCall<REQ, RES> {
        return TestGrpcCall.makeGrpcCall {
            error(
                "FakeCatalogsServiceClient does not implement this RPC (not used in shop-integration tests)",
            )
        }
    }
}

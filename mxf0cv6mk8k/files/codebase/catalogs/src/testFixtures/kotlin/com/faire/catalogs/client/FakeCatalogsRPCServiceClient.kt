package com.faire.catalogs.client

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceCreateProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceDeleteProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceFindEligibleProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetMispricingIssuesStatsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalCreateProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetOwningBrandsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetPrepacksBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalUnpublishProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceListProductsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSearchEligibleProductsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSearchEligibleProductsExternalBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSetProductGeoRestrictionsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSetProductTagsBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRemoveProductImageBlockingServer
import com.faire.catalogs.client.fake.MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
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
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.grpc.GrpcSignature
import com.faire.common.grpc.TestGrpcCall
import com.faire.core.env.ServiceName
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
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import javax.annotation.concurrent.ThreadSafe

/**
 * A fake implementation of [CatalogsRPCServiceClient] that can be used in tests.
 */
@ThreadSafe
@Singleton
class FakeCatalogsRPCServiceClient @Inject internal constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,

    // This one is special, this data isn't represented in events as it's a direct RPC. Fakes use events, this needs to
    // be a mock specifically.
    private val mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer:
    MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer,

    private val fakeCatalogsRPCServiceCreateProductBlockingServer: FakeCatalogsRPCServiceCreateProductBlockingServer,
    private val fakeCatalogsRPCServiceUpdateProductBlockingServer: FakeCatalogsRPCServiceUpdateProductBlockingServer,
    private val fakeCatalogsRPCServiceSetProductTagsBlockingServer: FakeCatalogsRPCServiceSetProductTagsBlockingServer,
    private val fakeCatalogsRPCServiceSetProductGeoRestrictionsBlockingServer:
    FakeCatalogsRPCServiceSetProductGeoRestrictionsBlockingServer,
    private val fakeCatalogsRPCServiceInternalGetOwningBrandsBlockingServer:
    FakeCatalogsRPCServiceInternalGetOwningBrandsBlockingServer,
    private val fakeCatalogsRPCServiceInternalCreateProductBlockingServer:
    FakeCatalogsRPCServiceInternalCreateProductBlockingServer,
    private val fakeCatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer:
    FakeCatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer,
    private val fakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer:
    FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer,
    private val fakeCatalogsRPCServiceListProductsBlockingServer: FakeCatalogsRPCServiceListProductsBlockingServer,
    private val fakeCatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer:
    FakeCatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer,
    private val fakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer:
    FakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer,
    private val fakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer:
    FakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer,
    private val fakeCatalogsRPCServiceInternalGetPrepacksBlockingServer:
    FakeCatalogsRPCServiceInternalGetPrepacksBlockingServer,
    private val fakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer:
    FakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer,
    private val fakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer:
    FakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer,
    private val fakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer:
    FakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer,
    private val fakeCatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer:
    FakeCatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer,
    private val fakeCatalogsRPCServiceDeleteProductBlockingServer: FakeCatalogsRPCServiceDeleteProductBlockingServer,
    private val fakeCatalogsRPCServiceSearchEligibleProductsBlockingServer:
    FakeCatalogsRPCServiceSearchEligibleProductsBlockingServer,
    private val fakeCatalogsRPCServiceSearchEligibleProductsExternalBlockingServer:
    FakeCatalogsRPCServiceSearchEligibleProductsExternalBlockingServer,
    private val fakeCatalogsRPCServiceFindEligibleProductBlockingServer:
    FakeCatalogsRPCServiceFindEligibleProductBlockingServer,
    private val fakeCatalogsRemoveProductImageBlockingServer: FakeCatalogsRemoveProductImageBlockingServer,
    private val fakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer:
    FakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer,
    private val fakeCatalogsRPCServiceInternalUnpublishProductBlockingServer:
    FakeCatalogsRPCServiceInternalUnpublishProductBlockingServer,
    private val fakeCatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer:
    FakeCatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer,
    private val fakeCatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer:
    FakeCatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer,
    private val fakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer:
    FakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer,
    private val fakeCatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer:
    FakeCatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer,
    private val fakeCatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer:
    FakeCatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer,
    private val fakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer:
    FakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer,
    private val fakeCatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer:
    FakeCatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer,
    private val fakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer:
    FakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer,
    private val fakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer:
    FakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer,
    private val fakeCatalogsRPCServiceGetMispricingIssuesStatsBlockingServer:
    FakeCatalogsRPCServiceGetMispricingIssuesStatsBlockingServer,
) : CatalogsRPCServiceClient {
    val emittingService = ServiceName("catalogs")

    fun <REQ, RES> takeRequests(func: GrpcSignature<REQ, RES>): List<REQ>
        where REQ : Message<REQ, *>,
              RES : Message<RES, *> {
        return requestRecorder.takeRequests(func)
    }

    fun clearRequests() {
        requestRecorder.clear()
    }

    fun <REQ, RES> throwException(
        func: GrpcSignature<REQ, RES>,
        provider: () -> Throwable,
    ) where REQ : Message<REQ, *>,
            RES : Message<RES, *> {
        requestRecorder.throwException(func = func, provider = provider)
    }

    override fun CreateProduct(): GrpcCall<CreateProductRequest, CreateProductResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceCreateProductBlockingServer::CreateProduct)
    }

    override fun UpdateProduct(): GrpcCall<UpdateProductRequest, UpdateProductResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceUpdateProductBlockingServer::UpdateProduct)
    }

    override fun SetProductTags(): GrpcCall<SetProductTagsRequest, SetProductTagsResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceSetProductTagsBlockingServer::SetProductTags)
    }

    override fun SetProductGeoRestrictions():
        GrpcCall<SetProductGeoRestrictionsRequest, SetProductGeoRestrictionsResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceSetProductGeoRestrictionsBlockingServer::SetProductGeoRestrictions,
        )
    }

    override fun PatchProductVariantOptionSets():
        GrpcCall<PatchProductVariantOptionSetsRequest, PatchProductVariantOptionSetsResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer::PatchProductVariantOptionSets,
        )
    }

    override fun DeleteProduct(): GrpcCall<DeleteProductRequest, DeleteProductResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceDeleteProductBlockingServer::DeleteProduct,
        )
    }

    override fun RemoveProductImage():
        GrpcCall<RemoveProductImageRequest, RemoveProductImageResponse> {
        return fakeGrpc(fakeCatalogsRemoveProductImageBlockingServer::RemoveProductImage)
    }

    override fun ResetCategoryTreeNodeProductLinks():
        GrpcCall<ResetCategoryTreeNodeProductLinksRequest, ResetCategoryTreeNodeProductLinksResponse> {
        return fakeGrpc { request ->
            requestRecorder.recordRequestAndThrowIfSet(
                CatalogsRPCServiceClient::ResetCategoryTreeNodeProductLinks,
                request,
            )

            TODO("Not yet implemented")
        }
    }

    override fun GetProductVariationMapLocalizedData():
        GrpcCall<InternalGetProductVariationLocalizedDataRequest, InternalGetProductVariationLocalizedDataResponse> {
        return fakeGrpc(
            mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
            ::GetProductVariationMapLocalizedData,
        )
    }

    override fun BulkUpdateProductsLifecycleState():
        GrpcCall<BulkUpdateProductLifecycleStateRequest, BulkUpdateProductLifecycleStateResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer::BulkUpdateProductsLifecycleState,
        )
    }

    override fun InternalGetProductsForBrand():
        GrpcCall<InternalGetProductsForBrandRequest, InternalGetProductsForBrandResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer::InternalGetProductsForBrand,
        )
    }

    override fun GetPrepacks(): GrpcCall<GetPrepacksRequest, GetPrepacksResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalGetPrepacksBlockingServer::GetPrepacks,
        )
    }

    override fun InternalGetOwningBrands():
        GrpcCall<InternalGetOwningBrandsRequest, InternalGetOwningBrandsResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceInternalGetOwningBrandsBlockingServer::InternalGetOwningBrands)
    }

    override fun InternalCreateProduct():
        GrpcCall<InternalCreateProductRequest, InternalCreateProductResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalCreateProductBlockingServer::InternalCreateProduct,
        )
    }

    override fun InternalUnpublishProduct():
        GrpcCall<InternalUnpublishProductRequest, InternalUnpublishProductResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceInternalUnpublishProductBlockingServer::InternalUnpublishProduct)
    }

    override fun InternalUpdateProductOptionPrices():
        GrpcCall<InternalUpdateProductOptionPricesRequest, InternalUpdateProductOptionPricesResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer::InternalUpdateProductOptionPrices,
        )
    }

    override fun GetProductOptionsLocalizedData():
        GrpcCall<InternalGetProductOptionsLocalizedDataRequest, InternalGetProductOptionsLocalizedDataResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceGetProductOptionsLocalizedDataBlockingServer::GetProductOptionsLocalizedData,
        )
    }

    override fun InternalBulkCreatePrepacks():
        GrpcCall<InternalBulkCreatePrepacksRequest, InternalBulkCreatePrepacksResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer::InternalBulkCreatePrepacks,
        )
    }

    override fun InternalBulkUpdatePrepacks():
        GrpcCall<InternalBulkUpdatePrepacksRequest, InternalBulkUpdatePrepacksResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer::InternalBulkUpdatePrepacks,
        )
    }

    override fun InternalBulkDeletePrepacks():
        GrpcCall<InternalBulkDeletePrepacksRequest, InternalBulkDeletePrepacksResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer::InternalBulkDeletePrepacks,
        )
    }

    override fun ListProducts(): GrpcCall<ListProductsRequest, ListProductsResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceListProductsBlockingServer::ListProducts)
    }

    override fun ListProductsExceedingOrderMinimum():
        GrpcCall<ListProductsExceedingOrderMinimumRequest, ListProductsExceedingOrderMinimumResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer::ListProductsExceedingOrderMinimum,
        )
    }

    override fun SearchEligibleProducts():
        GrpcCall<InternalSearchEligibleProductsRequest, InternalSearchEligibleProductsResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceSearchEligibleProductsBlockingServer::SearchEligibleProducts)
    }
    override fun FindEligibleProduct(): GrpcCall<FindEligibleProductRequest, FindEligibleProductResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceFindEligibleProductBlockingServer::FindEligibleProduct)
    }

    override fun SearchEligibleProductsExternal():
        GrpcCall<SearchEligibleProductsRequest, SearchEligibleProductsResponse> {
        return fakeGrpc(fakeCatalogsRPCServiceSearchEligibleProductsExternalBlockingServer::SearchEligibleProductsExternal)
    }

    override fun InternalGetPotentiallyDeletedProductOption():
        GrpcCall<
            InternalGetPotentiallyDeletedProductOptionRequest,
            InternalGetPotentiallyDeletedProductOptionResponse,
            > {
        return fakeGrpc(
            fakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
            ::InternalGetPotentiallyDeletedProductOption,
        )
    }

    override fun InternalFetchEntityEventPayload(): GrpcCall<FetchEntitiesRequest, FetchEntitiesResponse> {
        return fakeGrpc(
            handler = fakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
            ::InternalFetchEntityEventPayload,
        )
    }

    override fun UpdateProductTaxonomyAttributeValues():
        GrpcCall<UpdateProductTaxonomyAttributeValuesRequest, UpdateProductTaxonomyAttributeValuesResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer::UpdateProductTaxonomyAttributeValues,
        )
    }

    override fun GetProductOptionFulfillmentStrategies():
        GrpcCall<GetProductOptionFulfillmentStrategiesRequest, GetProductOptionFulfillmentStrategiesResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer
            ::GetProductOptionFulfillmentStrategies,
        )
    }

    override fun GetProductOptionFulfillmentPreferences():
        GrpcCall<GetProductFulfillmentPreferencesRequest, GetProductFulfillmentPreferencesResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
            ::GetProductOptionFulfillmentPreferences,
        )
    }

    override fun UpdateProductOptionFulfillmentPreferences():
        GrpcCall<UpdateProductFulfillmentPreferencesRequest, UpdateProductFulfillmentPreferencesResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer
            ::UpdateProductOptionFulfillmentPreferences,
        )
    }

    override fun UpdateProductOptionFulfillmentStrategies():
        GrpcCall<UpdateProductOptionFulfillmentStrategiesRequest, UpdateProductOptionFulfillmentStrategiesResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
            ::UpdateProductOptionFulfillmentStrategies,
        )
    }

    override fun InternalMoveProductOptionsToMultiLocationInventory(): GrpcCall<
        InternalMoveProductOptionsToMultiLocationInventoryRequest,
        InternalMoveProductOptionsToMultiLocationInventoryResponse,
        > {
        return fakeGrpc { request ->
            requestRecorder.recordRequestAndThrowIfSet(
                CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory,
                request,
            )
            InternalMoveProductOptionsToMultiLocationInventoryResponse()
        }
    }

    override fun SearchWebBridgeProducts():
        GrpcCall<SearchWebBridgeProductsRpcRequest, SearchWebBridgeProductsRpcResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceSearchWebBridgeProductsBlockingServer::SearchWebBridgeProducts,
        )
    }

    override fun GetDescriptionGenerationStatus():
        GrpcCall<GetRecommendationGenerationStatusRequest, GetRecommendationGenerationStatusResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer::GetDescriptionGenerationStatus,
        )
    }

    override fun GetAppliedRecommendationsForProduct():
        GrpcCall<GetAppliedRecommendationsForProductRequest, GetAppliedRecommendationsForProductResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer
            ::GetAppliedRecommendationsForProduct,
        )
    }

    override fun GetMispricingIssuesStats():
        GrpcCall<GetMispricingIssuesStatsRequest, GetMispricingIssuesStatsResponse> {
        return fakeGrpc(
            fakeCatalogsRPCServiceGetMispricingIssuesStatsBlockingServer::GetMispricingIssuesStats,
        )
    }

    override fun GetProductFaireCategoryPaths():
        GrpcCall<GetProductFaireCategoryPathsRequest, GetProductFaireCategoryPathsResponse> {
        return fakeGrpc { request ->
            GetProductFaireCategoryPathsResponse(
                paths = request.productTokens.map { productToken ->
                    GetProductFaireCategoryPathsResponse.ProductFaireCategoryPath(
                        productToken = productToken,
                    )
                },
            )
        }
    }

    private fun <REQ : Message<REQ, *>, RES : Message<RES, *>> fakeGrpc(
        handler: (request: REQ) -> RES,
    ): GrpcCall<REQ, RES> = TestGrpcCall.makeGrpcCall(handler)
}

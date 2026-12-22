package com.faire.catalogs.client

import com.faire.catalogs.client.fake.FakeClearProductTaxProfileBlockingServer
import com.faire.catalogs.client.fake.FakeUpdateProductTaxProfileBlockingServer
import com.faire.catalogs.proto.ApplyPredictedTaxonomyTypeRequest
import com.faire.catalogs.proto.ApplyPredictedTaxonomyTypeResponse
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClient
import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.ClearProductTaxProfileResponse
import com.faire.catalogs.proto.CreateBrandProductTagsRequest
import com.faire.catalogs.proto.DeleteAllProductsForBrandRequest
import com.faire.catalogs.proto.DeleteAllProductsForBrandResponse
import com.faire.catalogs.proto.DeleteBrandProductTagAssociationRequest
import com.faire.catalogs.proto.GetAllBrandProductTagsRequest
import com.faire.catalogs.proto.GetAssociatedBrandProductTagsRequest
import com.faire.catalogs.proto.GetBrandProductRequest
import com.faire.catalogs.proto.GetBrandProductTagsForProductsRequest
import com.faire.catalogs.proto.GetDelistedProductsCountRequest
import com.faire.catalogs.proto.GetPrePackConfigsRequest
import com.faire.catalogs.proto.GetProductAttributeCoveragePhaseRequest
import com.faire.catalogs.proto.GetProductAttributeCoveragePhaseResponse
import com.faire.catalogs.proto.GetProductAttributeCoverageSummaryRequest
import com.faire.catalogs.proto.GetSelectedProductTokensRequest
import com.faire.catalogs.proto.GetSelectedProductTokensResponse
import com.faire.catalogs.proto.MigratingBatchUpdateProductResultRequest
import com.faire.catalogs.proto.MigratingBulkDeleteProductsRequest
import com.faire.catalogs.proto.MigratingIgnoreProductNonReturnabilityRequest
import com.faire.catalogs.proto.MigratingSubmitBulkPredictTaxonomyRequest
import com.faire.catalogs.proto.MigratingSubmitProductBatchUpdateRequest
import com.faire.catalogs.proto.MigratingUpdateProductVariationAttributesRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileResponse
import com.faire.common.grpc.TestGrpcCall
import com.faire.proto.admin.PredictTaxonomyResponse
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.BatchUpdateProductCollectionsResponse
import com.faire.proto.data.BulkDeleteProductsResponse
import com.faire.proto.data.CreateBrandProductRequest
import com.faire.proto.data.CreateBrandProductResponse
import com.faire.proto.data.CreateBrandProductTagResponse
import com.faire.proto.data.DeleteBrandProductTagAssociationResponse
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.GetAllBrandProductTagsResponse
import com.faire.proto.data.GetAssociatedBrandProductTagsResponse
import com.faire.proto.data.GetBrandProductTagsForProductsResponse
import com.faire.proto.data.GetProductsVariationAttributesRequest
import com.faire.proto.data.GetProductsVariationAttributesResponse
import com.faire.proto.data.IgnoreProductNonReturnabilityResponse
import com.faire.proto.data.PrePackConfigsResponse
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.data.UpdateProductTariffInformationRequest
import com.faire.proto.data.UpdateProductTariffInformationResponse
import com.faire.proto.data.UpdateProductVariationAttributesResponse
import com.faire.proto.external.api.GetBatchOperationResultsResponse
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountResponse
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsResponse
import com.faire.proto.product.ProductAttributeCoverageSummaryResponse
import com.faire.proto.product.SubmitProductBatchUpdateResponse
import com.faire.proto.product_delisting.DelistedProductsCountResponse
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import com.faire.proto.products.GetBrandProductResponse
import com.faire.proto.products.GetProductsBatchRequest
import com.faire.proto.products.GetProductsBatchResponse
import com.squareup.wire.GrpcCall
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A fake implementation of [CatalogsRPCServiceClient] that can be used in tests.
 */
@Singleton
internal class FakeCatalogsRPCServiceMigratingApisClient @Inject internal constructor(
    private val fakeClearProductTaxProfileBlockingServer: FakeClearProductTaxProfileBlockingServer,
    private val fakeUpdateProductTaxProfileBlockingServer: FakeUpdateProductTaxProfileBlockingServer,
) : CatalogsRPCServiceMigratingApisClient {
    override fun GetBatchProducts(): GrpcCall<GetProductsBatchRequest, GetProductsBatchResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetBatchProducts.name}")
    }

    override fun GetDelistedProductsCount(): GrpcCall<GetDelistedProductsCountRequest, DelistedProductsCountResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetDelistedProductsCount.name}")
    }

    override fun GetBrandProducts(): GrpcCall<GetBrandProductsRequest, GetBrandProductsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetBrandProducts.name}")
    }

    override fun GetBrandProduct(): GrpcCall<GetBrandProductRequest, GetBrandProductResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetBrandProduct.name}")
    }

    override fun CreateOrUpdatePrepackBatch():
        GrpcCall<BatchUpdateProductCollectionsRequest, BatchUpdateProductCollectionsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::CreateOrUpdatePrepackBatch.name}")
    }

    override fun GetBrandRecentlyAddedDraftProducts():
        GrpcCall<GetBrandRecentlyAddedDraftProductsRequest, GetBrandRecentlyAddedDraftProductsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetBrandRecentlyAddedDraftProducts.name}")
    }

    override fun GetBrandRecentlyAddedDraftProductsCount():
        GrpcCall<GetBrandRecentlyAddedDraftProductsCountRequest, GetBrandRecentlyAddedDraftProductsCountResponse> {
        throw NotImplementedError(
            "This method is not meant to be called: ${::GetBrandRecentlyAddedDraftProductsCount.name}",
        )
    }

    // If a product token doesn't exist, we don't return a result as we would need to invalidate the cache in
    override fun GetPrePackConfigs(): GrpcCall<GetPrePackConfigsRequest, PrePackConfigsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetPrePackConfigs.name}")
    }

    override fun UpdateBrandProduct(): GrpcCall<UpdateBrandProductRequest, UpdateBrandProductResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::UpdateBrandProduct.name}")
    }

    override fun DeleteProductMigrating(): GrpcCall<DeleteProductRequest, DeleteProductResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::DeleteProductMigrating.name}")
    }

    override fun AdminDeleteAllProductsForBrandAsync():
        GrpcCall<DeleteAllProductsForBrandRequest, DeleteAllProductsForBrandResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::AdminDeleteAllProductsForBrandAsync.name}")
    }

    override fun CreateBrandProduct(): GrpcCall<CreateBrandProductRequest, CreateBrandProductResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::CreateBrandProduct.name}")
    }

    override fun GetProductsVariationAttributes():
        GrpcCall<GetProductsVariationAttributesRequest, GetProductsVariationAttributesResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetProductsVariationAttributes.name}")
    }

    override fun UpdateProductVariationAttributes():
        GrpcCall<MigratingUpdateProductVariationAttributesRequest, UpdateProductVariationAttributesResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::UpdateProductVariationAttributes.name}")
    }

    override fun UpdateTariffInformation():
        GrpcCall<UpdateProductTariffInformationRequest, UpdateProductTariffInformationResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::UpdateTariffInformation.name}")
    }

    override fun BatchUpdateProduct():
        GrpcCall<MigratingSubmitProductBatchUpdateRequest, SubmitProductBatchUpdateResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::BatchUpdateProduct.name}")
    }

    override fun BatchUpdateProductResults():
        GrpcCall<MigratingBatchUpdateProductResultRequest, GetBatchOperationResultsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::BatchUpdateProductResults.name}")
    }

    override fun CreateProductTags(): GrpcCall<CreateBrandProductTagsRequest, CreateBrandProductTagResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::CreateProductTags.name}")
    }

    override fun GetBrandProductTagsForProducts(): GrpcCall<
        GetBrandProductTagsForProductsRequest,
        GetBrandProductTagsForProductsResponse,
        > {
        throw NotImplementedError("This method is not meant to be called: ${::GetBrandProductTagsForProducts.name}")
    }

    override fun GetAllProductTags(): GrpcCall<GetAllBrandProductTagsRequest, GetAllBrandProductTagsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetAllProductTags.name}")
    }

    override fun DeleteProductTagAssociation():
        GrpcCall<DeleteBrandProductTagAssociationRequest, DeleteBrandProductTagAssociationResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::DeleteProductTagAssociation.name}")
    }

    override fun FindEligibleProduct(): GrpcCall<FindEligibleProductRequest, FindEligibleProductResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::FindEligibleProduct.name}")
    }

    override fun SearchEligibleProducts(): GrpcCall<SearchEligibleProductsRequest, SearchEligibleProductsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::SearchEligibleProducts.name}")
    }

    override fun SubmitBulkPredictTaxonomy():
        GrpcCall<MigratingSubmitBulkPredictTaxonomyRequest, PredictTaxonomyResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::SubmitBulkPredictTaxonomy.name}")
    }

    override fun BulkDeleteProducts(): GrpcCall<MigratingBulkDeleteProductsRequest, BulkDeleteProductsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::BulkDeleteProducts.name}")
    }

    override fun GetAssociatedProductTags():
        GrpcCall<GetAssociatedBrandProductTagsRequest, GetAssociatedBrandProductTagsResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetAssociatedProductTags.name}")
    }

    override fun UpdateNonReturnability():
        GrpcCall<MigratingIgnoreProductNonReturnabilityRequest, IgnoreProductNonReturnabilityResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::UpdateNonReturnability.name}")
    }

    override fun ApplyPredictedTaxonomyType():
        GrpcCall<ApplyPredictedTaxonomyTypeRequest, ApplyPredictedTaxonomyTypeResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::ApplyPredictedTaxonomyType.name}")
    }

    override fun GetProductAttributeCoverageSummary():
        GrpcCall<GetProductAttributeCoverageSummaryRequest, ProductAttributeCoverageSummaryResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetProductAttributeCoverageSummary.name}")
    }

    override fun GetProductAttributeCoveragePhase():
        GrpcCall<GetProductAttributeCoveragePhaseRequest, GetProductAttributeCoveragePhaseResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetProductAttributeCoveragePhase.name}")
    }

  /*
   * Normally we would not implement fakes in migrating apis, but these methods [UpdateProductTaxProfile] and
   * [ClearProductTaxProfile] are used in [BulkProductsSheetProductChunkProcessor]
   * which will eventually be migrated to catalogs so we don't want to add long lived RPCs for them
   * but we need these implemented for tests to work until the feature is migrated.
   */

    override fun UpdateProductTaxProfile():
        GrpcCall<UpdateProductTaxProfileRequest, UpdateProductTaxProfileResponse> {
        return fakeGrpc(fakeUpdateProductTaxProfileBlockingServer::UpdateProductTaxProfile)
    }

    override fun ClearProductTaxProfile():
        GrpcCall<ClearProductTaxProfileRequest, ClearProductTaxProfileResponse> {
        return fakeGrpc(fakeClearProductTaxProfileBlockingServer::ClearProductTaxProfile)
    }

    override fun GetSelectedProductTokens():
        GrpcCall<GetSelectedProductTokensRequest, GetSelectedProductTokensResponse> {
        throw NotImplementedError("This method is not meant to be called: ${::GetSelectedProductTokens.name}")
    }

    private fun <REQ : Message<REQ, *>, RES : Message<RES, *>> fakeGrpc(
        handler: (request: REQ) -> RES,
    ): GrpcCall<REQ, RES> = TestGrpcCall.makeGrpcCall(handler)
}

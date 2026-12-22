package com.faire.carts

import com.faire.carts.proto.AcknowledgeBrandCartNudgedShadowRequest
import com.faire.carts.proto.AddItemsToCartRequest
import com.faire.carts.proto.AddItemsToCartResponse
import com.faire.carts.proto.AddOrIncrementCartItemsRequest
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.proto.AssociateUnlistedProductsRequest
import com.faire.carts.proto.AssociateUnlistedProductsResponse
import com.faire.carts.proto.CartsServiceClient
import com.faire.carts.proto.CheckReplicatedEntitiesRequest
import com.faire.carts.proto.CheckReplicatedEntitiesResponse
import com.faire.carts.proto.CheckoutCartRequest
import com.faire.carts.proto.CheckoutCartResponse
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventShadowResponse
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.CreateBrandInvoiceCartResponse
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.proto.CreateCartResponse
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsRequest
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsResponse
import com.faire.carts.proto.ExcludeProductTokensInCartRequest
import com.faire.carts.proto.ExcludeProductTokensInCartResponse
import com.faire.carts.proto.FetchBrandCartWithItemsRequest
import com.faire.carts.proto.FetchBrandCartWithItemsResponse
import com.faire.carts.proto.FetchCartItemsForBrandsRequest
import com.faire.carts.proto.FetchCartItemsForBrandsResponse
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.proto.GetAbandonedBrandCartNudgeV3Request
import com.faire.carts.proto.GetBrandCartAmountsRequest
import com.faire.carts.proto.GetBrandCartAmountsResponse
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsRequest
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsResponse
import com.faire.carts.proto.GetBrandsInCartRequest
import com.faire.carts.proto.GetCartBasicInfoRequest
import com.faire.carts.proto.GetCartBasicInfoResponse
import com.faire.carts.proto.GetCartItemsProductTokenInCartRequest
import com.faire.carts.proto.GetCartItemsProductTokenInCartResponse
import com.faire.carts.proto.GetCartShippingCostEstimateRequest
import com.faire.carts.proto.GetCartShippingCostEstimateResponse
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.carts.proto.GetCartTotalRequest
import com.faire.carts.proto.GetCartTotalResponse
import com.faire.carts.proto.GetCheckoutSummaryRequest
import com.faire.carts.proto.GetItemInventoryRequest
import com.faire.carts.proto.GetLeanCartItemRequest
import com.faire.carts.proto.GetLeanCartItemResponse
import com.faire.carts.proto.GetLeanCartRequest
import com.faire.carts.proto.GetLeanCartResponse
import com.faire.carts.proto.GetLeanCartsRequest
import com.faire.carts.proto.GetLeanCartsResponse
import com.faire.carts.proto.GetOldestCartItemCreatedAtRequest
import com.faire.carts.proto.GetOldestCartItemCreatedAtResponse
import com.faire.carts.proto.GetOrderCartDataRequest
import com.faire.carts.proto.GetOrderCartDataResponse
import com.faire.carts.proto.GetPotentialBrandCartReviewersRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensRequest
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensResponse
import com.faire.carts.proto.GetRecentlyPurchasableCartItemRequest
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.proto.GetTaxDetailsForBrandCartsRequest
import com.faire.carts.proto.GetTaxDetailsForBrandCartsResponse
import com.faire.carts.proto.GetUnlistedProductCountRequest
import com.faire.carts.proto.GetUnlistedProductCountResponse
import com.faire.carts.proto.GetUnlistedProductsRequest
import com.faire.carts.proto.GetUnlistedProductsResponse
import com.faire.carts.proto.SessionlessAddOrIncrementCartItemsRequest
import com.faire.carts.proto.SetBrokerageFeeEstimatesRequest
import com.faire.carts.proto.SetBrokerageFeeEstimatesResponse
import com.faire.carts.proto.SetBrokerageFeeForBrandCartRequest
import com.faire.carts.proto.SetBrokerageFeeForBrandCartResponse
import com.faire.carts.proto.SetCartActiveRequest
import com.faire.carts.proto.SetCartActiveResponse
import com.faire.carts.proto.SetCartRetailerRequest
import com.faire.carts.proto.SetCartRetailerResponse
import com.faire.carts.proto.SetImportFeesRequest
import com.faire.carts.proto.SetImportFeesResponse
import com.faire.carts.proto.SetTaxDetailsRequest
import com.faire.carts.proto.SetTaxDetailsResponse
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartRequest
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartResponse
import com.faire.carts.proto.UpdateAutoMovedBrandCartsRequest
import com.faire.carts.proto.UpdateAutoMovedBrandCartsResponse
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartResponse
import com.faire.carts.proto.UpdateCartItemQuantityRequest
import com.faire.carts.proto.UpdateCartItemQuantityResponse
import com.faire.carts.proto.UpdateRequestedShipDateRequest
import com.faire.carts.proto.UpdateRequestedShipDateResponse
import com.faire.carts.proto.ValidateCartItemsForOrderRequest
import com.faire.carts.proto.ValidateCartItemsForOrderResponse
import com.faire.common.grpc.TestGrpcCall
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse
import com.faire.proto.carts.AcknowledgeBrandCartNudgedResponse
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.carts.GetBrandCartsCollaboratorsRequest
import com.faire.proto.carts.GetBrandCartsCollaboratorsResponse
import com.faire.proto.carts.GetBrandsInCartResponse
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.carts.ItemInventoryResponse
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A no-op implementation of [CartsServiceClient] for use in tests.
 * It can be installed using [NoopCartsServiceClientModule] if the test does not care about carts result.
 */
@Singleton
class NoopTestCartsServiceClient @Inject internal constructor() : CartsServiceClient {

    override fun GetBrandCartsCollaborators():
        GrpcCall<GetBrandCartsCollaboratorsRequest, GetBrandCartsCollaboratorsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetBrandCartsCollaboratorsResponse()
        }
    }

    override fun CreateBrandCartReviewRequest():
        GrpcCall<CreateBrandCartReviewRequestEventShadowRequest, CreateBrandCartReviewRequestEventShadowResponse> {
        return TestGrpcCall.makeGrpcCall {
            CreateBrandCartReviewRequestEventShadowResponse()
        }
    }

    override fun GetPotentialBrandCartReviewers():
        GrpcCall<GetPotentialBrandCartReviewersRequest, GetPotentialBrandCartReviewersResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetPotentialBrandCartReviewersResponse()
        }
    }

    override fun GetItemInventory(): GrpcCall<GetItemInventoryRequest, ItemInventoryResponse> {
        return TestGrpcCall.makeGrpcCall {
            ItemInventoryResponse()
        }
    }

    override fun GetBrandsInCart(): GrpcCall<GetBrandsInCartRequest, GetBrandsInCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetBrandsInCartResponse()
        }
    }

    override fun GetCartSummary(): GrpcCall<GetCartSummaryRequest, CartSummaryResponseV2> {
        return TestGrpcCall.makeGrpcCall {
            CartSummaryResponseV2()
        }
    }

    override fun GetFaireSourceCartSummary(): GrpcCall<GetFaireSourceCartSummaryRequest, CartSummaryResponseV2> {
        return TestGrpcCall.makeGrpcCall {
            CartSummaryResponseV2()
        }
    }

    override fun GetCheckoutSummary(): GrpcCall<GetCheckoutSummaryRequest, CheckoutSummaryResponseV2> {
        return TestGrpcCall.makeGrpcCall {
            CheckoutSummaryResponseV2()
        }
    }

    override fun GetAbandonedBrandCartNudge():
        GrpcCall<GetAbandonedBrandCartNudgeRequest, AbandonedBrandCartNudgeResponse> {
        return TestGrpcCall.makeGrpcCall {
            AbandonedBrandCartNudgeResponse()
        }
    }

    override fun GetAbandonedBrandCartNudgeV3():
        GrpcCall<GetAbandonedBrandCartNudgeV3Request, GetAbandonedBrandCartNudgeV3Response> {
        return TestGrpcCall.makeGrpcCall {
            GetAbandonedBrandCartNudgeV3Response()
        }
    }

    override fun AcknowledgeBrandCartNudged():
        GrpcCall<AcknowledgeBrandCartNudgedShadowRequest, AcknowledgeBrandCartNudgedResponse> {
        return TestGrpcCall.makeGrpcCall {
            AcknowledgeBrandCartNudgedResponse()
        }
    }

    override fun GetLeanCart(): GrpcCall<GetLeanCartRequest, GetLeanCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetLeanCartResponse()
        }
    }

    override fun GetLeanCarts(): GrpcCall<GetLeanCartsRequest, GetLeanCartsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetLeanCartsResponse()
        }
    }

    override fun GetLeanCartItem(): GrpcCall<GetLeanCartItemRequest, GetLeanCartItemResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetLeanCartItemResponse()
        }
    }

    override fun GetCartBasicInfo(): GrpcCall<GetCartBasicInfoRequest, GetCartBasicInfoResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetCartBasicInfoResponse()
        }
    }

    override fun GetReadyToCheckoutBrandTokens(): GrpcCall<GetReadyToCheckoutBrandTokensRequest, GetReadyToCheckoutBrandTokensResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetReadyToCheckoutBrandTokensResponse()
        }
    }

    override fun CreateCart(): GrpcCall<CreateCartRequest, CreateCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            CreateCartResponse()
        }
    }

    override fun CreateBrandInvoiceCart(): GrpcCall<CreateBrandInvoiceCartRequest, CreateBrandInvoiceCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            CreateBrandInvoiceCartResponse()
        }
    }

    override fun SetCartActive(): GrpcCall<SetCartActiveRequest, SetCartActiveResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetCartActiveResponse()
        }
    }

    override fun CheckoutCart(): GrpcCall<CheckoutCartRequest, CheckoutCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            CheckoutCartResponse()
        }
    }

    override fun UpdateRequestedShipDate(): GrpcCall<UpdateRequestedShipDateRequest, UpdateRequestedShipDateResponse> {
        return TestGrpcCall.makeGrpcCall {
            UpdateRequestedShipDateResponse()
        }
    }

    override fun UpdateCartItemQuantity(): GrpcCall<UpdateCartItemQuantityRequest, UpdateCartItemQuantityResponse> {
        return TestGrpcCall.makeGrpcCall {
            UpdateCartItemQuantityResponse()
        }
    }

    override fun SetCartRetailer(): GrpcCall<SetCartRetailerRequest, SetCartRetailerResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetCartRetailerResponse()
        }
    }

    override fun GetCartTotal(): GrpcCall<GetCartTotalRequest, GetCartTotalResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetCartTotalResponse()
        }
    }

    override fun GetBrandCartAmounts(): GrpcCall<GetBrandCartAmountsRequest, GetBrandCartAmountsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetBrandCartAmountsResponse()
        }
    }

    override fun GetOldestCartItemCreatedAt():
        GrpcCall<GetOldestCartItemCreatedAtRequest, GetOldestCartItemCreatedAtResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetOldestCartItemCreatedAtResponse()
        }
    }

    override fun GetCartItemsProductTokenInCart():
        GrpcCall<GetCartItemsProductTokenInCartRequest, GetCartItemsProductTokenInCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetCartItemsProductTokenInCartResponse()
        }
    }

    override fun FetchCartItemsForBrands(): GrpcCall<FetchCartItemsForBrandsRequest, FetchCartItemsForBrandsResponse> {
        return TestGrpcCall.makeGrpcCall {
            FetchCartItemsForBrandsResponse()
        }
    }

    override fun ExcludeProductTokensInCart():
        GrpcCall<ExcludeProductTokensInCartRequest, ExcludeProductTokensInCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            ExcludeProductTokensInCartResponse()
        }
    }

    override fun FetchBrandCartWithItems(): GrpcCall<FetchBrandCartWithItemsRequest, FetchBrandCartWithItemsResponse> {
        return TestGrpcCall.makeGrpcCall {
            FetchBrandCartWithItemsResponse()
        }
    }

    override fun ValidateCartItemsForOrder():
        GrpcCall<ValidateCartItemsForOrderRequest, ValidateCartItemsForOrderResponse> {
        return TestGrpcCall.makeGrpcCall {
            ValidateCartItemsForOrderResponse()
        }
    }

    override fun GetOrderCartData(): GrpcCall<GetOrderCartDataRequest, GetOrderCartDataResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetOrderCartDataResponse()
        }
    }

    override fun AddItemsToCart(): GrpcCall<AddItemsToCartRequest, AddItemsToCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            AddItemsToCartResponse()
        }
    }

    override fun AddOrIncrementCartItems(): GrpcCall<AddOrIncrementCartItemsRequest, AddOrIncrementCartItemsResponse> {
        return TestGrpcCall.makeGrpcCall {
            AddOrIncrementCartItemsResponse()
        }
    }

    override fun SessionlessAddOrIncrementCartItems():
        GrpcCall<SessionlessAddOrIncrementCartItemsRequest, AddOrIncrementCartItemsResponse> {
        return TestGrpcCall.makeGrpcCall {
            AddOrIncrementCartItemsResponse()
        }
    }

    override fun GetUnlistedProductCount(): GrpcCall<GetUnlistedProductCountRequest, GetUnlistedProductCountResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetUnlistedProductCountResponse()
        }
    }

    override fun AssociateUnlistedProducts():
        GrpcCall<AssociateUnlistedProductsRequest, AssociateUnlistedProductsResponse> {
        return TestGrpcCall.makeGrpcCall {
            AssociateUnlistedProductsResponse()
        }
    }

    override fun GetUnlistedProducts(): GrpcCall<GetUnlistedProductsRequest, GetUnlistedProductsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetUnlistedProductsResponse()
        }
    }

    override fun GetRecentlyPurchasableCartItem():
        GrpcCall<GetRecentlyPurchasableCartItemRequest, GetRecentlyPurchasableCartItemResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetRecentlyPurchasableCartItemResponse()
        }
    }

    override fun GetBrandInvoiceOrPurchaseOrderCarts():
        GrpcCall<GetBrandInvoiceOrPurchaseOrderCartsRequest, GetBrandInvoiceOrPurchaseOrderCartsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetBrandInvoiceOrPurchaseOrderCartsResponse()
        }
    }

    override fun UpdateBrandInvoiceOrPurchaseOrderCart():
        GrpcCall<UpdateBrandInvoiceOrPurchaseOrderCartRequest, UpdateBrandInvoiceOrPurchaseOrderCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            UpdateBrandInvoiceOrPurchaseOrderCartResponse()
        }
    }

    override fun ShouldUpdateBrandInvoiceCart():
        GrpcCall<ShouldUpdateBrandInvoiceCartRequest, ShouldUpdateBrandInvoiceCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            ShouldUpdateBrandInvoiceCartResponse()
        }
    }

    override fun CreateNewBrandInvoiceCartItems():
        GrpcCall<CreateNewBrandInvoiceCartItemsRequest, CreateNewBrandInvoiceCartItemsResponse> {
        return TestGrpcCall.makeGrpcCall {
            CreateNewBrandInvoiceCartItemsResponse()
        }
    }

    override fun GetTaxDetailsForBrandCarts():
        GrpcCall<GetTaxDetailsForBrandCartsRequest, GetTaxDetailsForBrandCartsResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetTaxDetailsForBrandCartsResponse()
        }
    }

    override fun SetTaxDetails(): GrpcCall<SetTaxDetailsRequest, SetTaxDetailsResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetTaxDetailsResponse()
        }
    }

    override fun UpdateAutoMovedBrandCarts():
        GrpcCall<UpdateAutoMovedBrandCartsRequest, UpdateAutoMovedBrandCartsResponse> {
        return TestGrpcCall.makeGrpcCall {
            UpdateAutoMovedBrandCartsResponse()
        }
    }

    override fun CheckReplicatedEntities(): GrpcCall<CheckReplicatedEntitiesRequest, CheckReplicatedEntitiesResponse> {
        return TestGrpcCall.makeGrpcCall {
            CheckReplicatedEntitiesResponse()
        }
    }

    override fun GetCartShippingCostEstimate():
        GrpcCall<GetCartShippingCostEstimateRequest, GetCartShippingCostEstimateResponse> {
        return TestGrpcCall.makeGrpcCall {
            GetCartShippingCostEstimateResponse()
        }
    }

    override fun SetBrokerageFeeEstimates():
        GrpcCall<SetBrokerageFeeEstimatesRequest, SetBrokerageFeeEstimatesResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetBrokerageFeeEstimatesResponse()
        }
    }

    override fun SetBrokerageFeeForBrandCart():
        GrpcCall<SetBrokerageFeeForBrandCartRequest, SetBrokerageFeeForBrandCartResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetBrokerageFeeForBrandCartResponse()
        }
    }

    override fun SetImportFees():
        GrpcCall<SetImportFeesRequest, SetImportFeesResponse> {
        return TestGrpcCall.makeGrpcCall {
            SetImportFeesResponse()
        }
    }
}

package com.faire.carts

import com.faire.carts.actions.AcknowledgeBrandCartNudgeShownAction
import com.faire.carts.actions.AcknowledgeCartItemUpdatesAction
import com.faire.carts.actions.AddItemsToCartAction
import com.faire.carts.actions.AddOrIncrementCartItemsAction
import com.faire.carts.actions.BatchUpdateCartItemSelectedAction
import com.faire.carts.actions.CheckReplicatedEntitiesAction
import com.faire.carts.actions.CheckoutCartAction
import com.faire.carts.actions.ComputeExpectedAddToCartAmountAction
import com.faire.carts.actions.CreateBrandCartReviewRequestAction
import com.faire.carts.actions.CreateBrandCartReviewRequestsAction
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.actions.CreateCartAction
import com.faire.carts.actions.CreateFaireSourceCartReviewAction
import com.faire.carts.actions.CreateNewBrandInvoiceCartItemsAction
import com.faire.carts.actions.ExcludeProductTokensInCartAction
import com.faire.carts.actions.FetchBrandCartWithItemsAction
import com.faire.carts.actions.FetchCartItemsForBrandsAction
import com.faire.carts.actions.FilterBrandsInActiveCartAction
import com.faire.carts.actions.GetAbandonedBrandCartNudgeAction
import com.faire.carts.actions.GetAbandonedCartNudgeActionV3
import com.faire.carts.actions.GetBrandCartAmountsAction
import com.faire.carts.actions.GetBrandCartsAction
import com.faire.carts.actions.GetBrandCartsCollaboratorsAction
import com.faire.carts.actions.GetBrandInvoiceOrPurchaseOrderCartsAction
import com.faire.carts.actions.GetBrandsInCartAction
import com.faire.carts.actions.GetBrandsInCartWithTotalsAction
import com.faire.carts.actions.GetCartBasicInfoAction
import com.faire.carts.actions.GetCartContextPanelAction
import com.faire.carts.actions.GetCartItemsProductTokenInCartAction
import com.faire.carts.actions.GetCartListSummaryAction
import com.faire.carts.actions.GetCartShippingCostEstimateAction
import com.faire.carts.actions.GetCartSummaryAction
import com.faire.carts.actions.GetCartTokenAction
import com.faire.carts.actions.GetCartTotalAction
import com.faire.carts.actions.GetCartV2Action
import com.faire.carts.actions.GetCheckoutSummaryAction
import com.faire.carts.actions.GetFaireSourceCartAction
import com.faire.carts.actions.GetFaireSourceCartPreviewAction
import com.faire.carts.actions.GetFaireSourceCartSummaryAction
import com.faire.carts.actions.GetItemInventoryAction
import com.faire.carts.actions.GetLeanCartAction
import com.faire.carts.actions.GetLeanCartItemAction
import com.faire.carts.actions.GetLeanCartsAction
import com.faire.carts.actions.GetOldestCartItemCreatedAtAction
import com.faire.carts.actions.GetOrderCartDataAction
import com.faire.carts.actions.GetPotentialBrandCartReviewersAction
import com.faire.carts.actions.GetPotentialBrandCartReviewersActionV2
import com.faire.carts.actions.GetReadyToCheckoutBrandTokensAction
import com.faire.carts.actions.GetTaxDetailsForBrandCartsAction
import com.faire.carts.actions.RemoveBrandsFromCartAction
import com.faire.carts.actions.ReplicatedEntitiesAction
import com.faire.carts.actions.SessionlessAddOrIncrementCartItemsAction
import com.faire.carts.actions.SetBrokerageFeeEstimatesAction
import com.faire.carts.actions.SetBrokerageFeeForBrandCartAction
import com.faire.carts.actions.SetCartActiveAction
import com.faire.carts.actions.SetCartRetailerAction
import com.faire.carts.actions.SetTaxDetailsAction
import com.faire.carts.actions.ShouldUpdateBrandInvoiceCartAction
import com.faire.carts.actions.UpdateBrandInvoiceOrPurchaseOrderCartAction
import com.faire.carts.actions.UpdateCartItemQuantityAction
import com.faire.carts.actions.UpdateCartV2Action
import com.faire.carts.actions.UpdateRequestedShipDateAction
import com.faire.carts.actions.ValidateCartItemsForOrderAction
import com.faire.carts.nudges.purchasability.GetRecentlyPurchasableCartItemAction
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.event.ReplicatedEntitiesService
import misk.web.WebActionModule

internal object CartsActionsModule : KAbstractModule() {
    override fun configure() {
        // Client-facing actions
        install(WebActionModule.create<GetCartV2Action>())
        install(WebActionModule.create<GetBrandCartsAction>())
        install(WebActionModule.create<UpdateCartV2Action>())
        install(WebActionModule.create<BatchUpdateCartItemSelectedAction>())
        install(WebActionModule.create<GetItemInventoryAction>())
        install(WebActionModule.create<GetBrandsInCartAction>())
        install(WebActionModule.create<FilterBrandsInActiveCartAction>())
        install(WebActionModule.create<GetBrandsInCartWithTotalsAction>())
        install(WebActionModule.create<GetAbandonedBrandCartNudgeAction>())
        install(WebActionModule.create<GetAbandonedCartNudgeActionV3>())
        install(WebActionModule.create<AcknowledgeBrandCartNudgeShownAction>())
        install(WebActionModule.create<AcknowledgeCartItemUpdatesAction>())
        install(WebActionModule.create<GetBrandCartsCollaboratorsAction>())
        install(WebActionModule.create<CreateBrandCartReviewRequestAction>())
        install(WebActionModule.create<CreateBrandCartReviewRequestsAction>())
        install(WebActionModule.create<CreateFaireSourceCartReviewAction>())
        install(WebActionModule.create<GetPotentialBrandCartReviewersAction>())
        install(WebActionModule.create<GetPotentialBrandCartReviewersActionV2>())
        install(WebActionModule.create<GetCartContextPanelAction>())
        install(WebActionModule.create<ComputeExpectedAddToCartAmountAction>())
        install(WebActionModule.create<GetFaireSourceCartAction>())
        install(WebActionModule.create<GetFaireSourceCartPreviewAction>())
        install(WebActionModule.create<GetCartListSummaryAction>())
        install(WebActionModule.create<GetCartSummaryAction>())
        install(WebActionModule.create<GetCheckoutSummaryAction>())
        install(WebActionModule.create<GetFaireSourceCartSummaryAction>())
        install(WebActionModule.create<RemoveBrandsFromCartAction>())
        install(WebActionModule.create<GetCartTokenAction>())

        // Actions for backend
        install(WebActionModule.create<GetLeanCartAction>())
        install(WebActionModule.create<GetLeanCartsAction>())
        install(WebActionModule.create<GetRecentlyPurchasableCartItemAction>())
        install(WebActionModule.create<GetLeanCartItemAction>())
        install(WebActionModule.create<GetCartBasicInfoAction>())
        install(WebActionModule.create<GetReadyToCheckoutBrandTokensAction>())
        install(WebActionModule.create<CreateCartAction>())
        install(WebActionModule.create<CreateBrandInvoiceCartAction>())
        install(WebActionModule.create<SetCartActiveAction>())
        install(WebActionModule.create<UpdateRequestedShipDateAction>())
        install(WebActionModule.create<UpdateCartItemQuantityAction>())
        install(WebActionModule.create<ValidateCartItemsForOrderAction>())
        install(WebActionModule.create<SetCartRetailerAction>())
        install(WebActionModule.create<CheckoutCartAction>())
        install(WebActionModule.create<SetTaxDetailsAction>())
        install(WebActionModule.create<GetTaxDetailsForBrandCartsAction>())
        install(WebActionModule.create<SetBrokerageFeeForBrandCartAction>())
        install(WebActionModule.create<SetBrokerageFeeEstimatesAction>())
        install(WebActionModule.create<GetOrderCartDataAction>())

        install(WebActionModule.create<GetCartTotalAction>())
        install(WebActionModule.create<GetBrandCartAmountsAction>())
        install(WebActionModule.create<GetOldestCartItemCreatedAtAction>())
        install(WebActionModule.create<GetCartItemsProductTokenInCartAction>())
        install(WebActionModule.create<ExcludeProductTokensInCartAction>())

        install(WebActionModule.create<FetchCartItemsForBrandsAction>())
        install(WebActionModule.create<FetchBrandCartWithItemsAction>())

        install(WebActionModule.create<GetCartShippingCostEstimateAction>())

        // Actions for other services
        install(WebActionModule.create<AddItemsToCartAction>())
        install(WebActionModule.create<AddOrIncrementCartItemsAction>())
        install(WebActionModule.create<SessionlessAddOrIncrementCartItemsAction>())

        // Actions for backend to support brand invoices (= draft orders) and purchase orders
        install(WebActionModule.create<GetBrandInvoiceOrPurchaseOrderCartsAction>())
        install(WebActionModule.create<UpdateBrandInvoiceOrPurchaseOrderCartAction>())
        install(WebActionModule.create<ShouldUpdateBrandInvoiceCartAction>())
        install(WebActionModule.create<CreateNewBrandInvoiceCartItemsAction>())

        // Internal API called by backend in smoke tests
        install(WebActionModule.create<CheckReplicatedEntitiesAction>())
        install(WebActionModule.create<ReplicatedEntitiesAction>())
        bind<ReplicatedEntitiesService>().to<CartsReplicatedEntitiesService>()
    }
}

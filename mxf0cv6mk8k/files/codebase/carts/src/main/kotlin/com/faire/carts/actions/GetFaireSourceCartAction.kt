package com.faire.carts.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.GetFaireSourceCartActionService
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.GetFaireSourceCartResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
@OpenForTesting
internal class GetFaireSourceCartAction @Inject internal constructor(
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val getFaireSourceCartActionService: GetFaireSourceCartActionService,
) : WebAction {

    @EndpointPriority(Priority.CRITICAL)
    @Get("/api/v2/carts/{cartToken}/faire-source-cart")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @Docs("Retrieves Faire Source cart information")
    fun getFaireSourceCart(
        @PathParam cartToken: Token<TokenType.CART>,
        @QueryParam("selected_brand_tokens") selectedBrandTokens: List<Token<TokenType.BRAND>>?,
        @QueryParam("is_side_cart") isSideCart: Boolean?,
        // Whether to count only selected items toward totals. Cannot be false if `include_only_selected_items` is true
        @QueryParam("include_only_selected_items_in_totals") includeOnlySelectedItemsInTotals: Boolean?,
        // Whether to remove unselected items from response. If false, they are returned with `selected: false` populated
        @QueryParam("include_only_selected_items") includeOnlySelectedItems: Boolean?,
    ): GetFaireSourceCartResponse {
        val retailer = actionScopedCartRetailer.get()
        if (!faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailer.token)) {
            // return empty response if retailer is not eligible for FBF benefits
            throw notFound()
        }
        return getFaireSourceCartActionService.getFaireSourceCart(
            cartToken = cartToken,
            retailer = retailer,
            selectedBrandTokens = selectedBrandTokens?.toSet(),
            isSideCart = isSideCart,
            includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )
    }
}

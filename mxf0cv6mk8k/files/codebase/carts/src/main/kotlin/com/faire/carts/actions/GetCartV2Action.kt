package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.api.NotFoundException
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.CartSetting.ANDROID_BRAND_CART_REPOSITORY_CACHE_260213
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandTokensRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.NonPaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_BY_BRAND_TOKENS
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_LOGGING_KEY
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_NON_PAGINATED
import com.faire.carts.actions.GetCartV2Action.Companion.GET_CART_RETIEVAL_TYPE_PAGINATED
import com.faire.carts.logging.CartSizePerformanceTracker
import com.faire.carts.logging.CartSizePerformanceTracker.CartResources.GET_CART
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.v2.CartDataFetcher
import com.faire.carts.v2.CartFetcher
import com.faire.carts.v2.CartRetailer
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CriticalUserJourney.ADD_TO_CART
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.misk.web.HttpActionResourceNameContainer
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.carts.CartV2
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.UserRole.RETAILER
import com.faire.recommendations.activity.CartUserInteractionLogger
import com.faire.scope.ActionLoggingMetadata
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(CART)
@OpenForTesting
internal class GetCartV2Action @Inject constructor(
    private val cartSizePerformanceTracker: CartSizePerformanceTracker,
    private val clock: Clock,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val cartFetcher: CartFetcher,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val cartUserInteractionLogger: CartUserInteractionLogger,
    private val cartDataFetcher: CartDataFetcher,
    private val actionScopedResourceNameContainer: ActionScoped<HttpActionResourceNameContainer?>,
    private val actionScopedLoggingMetadata: ActionScoped<ActionLoggingMetadata>,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : WebAction {
    @Get("/api/v2/carts/{cartToken}")
    @DarkReads
    @TagCriticalUserJourney([ADD_TO_CART])
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @MonitorLatency
    fun apiGetCart(
        @PathParam cartToken: String,
        @QueryParam("brand_tokens") brandTokens: List<String>?,
        @QueryParam("sort_brand_carts_by") sortBrandCartsBy: BrandCartsSortBy?,
        @QueryParam("shipping_method_type") shippingMethodType: ShippingMethod.ShippingMethodType?,
        @QueryParam("saved_for_later") savedForLater: Boolean?,
        @QueryParam("cursor") cursor: String?,
        @QueryParam("max_results") maxResults: Int?,
        @QueryParam("query") query: String?,
        @QueryParam("is_side_cart") isSideCart: Boolean?,
        // is_best_of_faire - filtering brand carts based on FBF status.
        // True returns only FBF brand carts, false returns no FBF carts, and null applies no filtering to brand carts
        // @deprecated Use has_fbf_benefits instead
        @QueryParam("is_best_of_faire") isBestOfFaire: Boolean?,
        // has_fbf_benefits - filtering brand carts based on FBF status.
        // True returns only FBF brand carts, false returns no FBF carts, and null applies no filtering to brand carts
        @QueryParam("has_fbf_benefits") hasFbfBenefits: Boolean?,
        // Whether to count only selected items toward totals. Cannot be false if `include_only_selected_items` is true
        @QueryParam("include_only_selected_items_in_totals") includeOnlySelectedItemsInTotals: Boolean?,
        // Whether to remove unselected items from response. If false, they are returned with `selected: false` populated
        @QueryParam("include_only_selected_items") includeOnlySelectedItems: Boolean?,
    ): CartV2 {
        val startTime = clock.currentTimeMillis()
        recordAndroidBrandCartRepositoryCacheSettingAccess()

        // Prioritize hasFbfBenefits over isBestOfFaire (deprecated)
        val effectiveFbfFilter = hasFbfBenefits ?: isBestOfFaire

        val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(
            GetCartRequest(
                cartToken = cartToken,
                brandTokens = brandTokens ?: listOf(),
                sortBrandCartsBy = sortBrandCartsBy,
                shippingMethodType = shippingMethodType,
                savedForLater = savedForLater,
                cursor = cursor,
                maxResults = maxResults,
                query = query,
                isSideCart = isSideCart,
                isBestOfFaire = effectiveFbfFilter,
                hasFbfBenefits = effectiveFbfFilter,
                includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
                includeOnlySelectedItems = includeOnlySelectedItems,
            ),
        )
        actionScopedResourceNameContainer.get()?.appendRetrievalType(validatedGetCartRequest.retrievalType)
        actionScopedLoggingMetadata.get().putRetrievalType(validatedGetCartRequest.retrievalType)

        val cart = try {
            val retailer = actionScopedCartRetailer.get()
            cartFetcher.getCartInformation(retailer, validatedGetCartRequest, includeEmptyBrandCarts = false).toCartV2()
        } catch (e: NotFoundException) {
            // Even if the retailer hasn't replicated yet, we still allow the request to go through if the cart is empty.
            getCartWithoutRetailer(validatedGetCartRequest, e)
        }
        cartUserInteractionLogger.recordCartInteraction(validatedGetCartRequest.cartToken.id)

        cartSizePerformanceTracker.track(
            numBrandCarts = cart.brandCarts.size,
            numCartItems = cart.brandCarts.sumOf { it.cartItems.size },
            duration = clock.currentTimeMillis() - startTime,
            resource = GET_CART,
        )

        return cart
    }

    private fun getCartWithoutRetailer(
        validatedGetCartRequest: ValidatedGetCartRequest,
        th: Throwable,
    ): CartV2 {
        val cartToken = validatedGetCartRequest.cartToken
        if (!cartDataFetcher.isCartEmpty(cartToken)) {
            throw th
        }

        return CartV2(token = cartToken.id)
    }

    private fun recordAndroidBrandCartRepositoryCacheSettingAccess() {
        val requestInformation = actionScopedRequestInformation.getIfInScope() ?: return
        if (!requestInformation.isAndroidApp || !requestInformation.isRetailerApp) return
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return
        settings.get(retailerSessionData, ANDROID_BRAND_CART_REPOSITORY_CACHE_260213)
    }

    companion object {
        val GET_CART_RETIEVAL_TYPE_LOGGING_KEY = "carts.get_cart_retrieval_type"
        val GET_CART_RETIEVAL_TYPE_PAGINATED = "paginated"
        val GET_CART_RETIEVAL_TYPE_NON_PAGINATED = "non-paginated"
        val GET_CART_RETIEVAL_TYPE_BY_BRAND_TOKENS = "by-brand-tokens"
    }
}

private val ValidatedGetCartRequest.retrievalType: String
    get() = when (retrievalParams) {
        is PaginatedFilteredBrandCartRetrievalParams -> GET_CART_RETIEVAL_TYPE_PAGINATED
        is NonPaginatedFilteredBrandCartRetrievalParams -> GET_CART_RETIEVAL_TYPE_NON_PAGINATED
        is BrandTokensRetrievalParams -> GET_CART_RETIEVAL_TYPE_BY_BRAND_TOKENS
    }

private fun HttpActionResourceNameContainer.appendRetrievalType(retrievalType: String) {
    append("/$retrievalType")
}

private fun ActionLoggingMetadata.putRetrievalType(retrievalType: String) {
    putIfAbsent(GET_CART_RETIEVAL_TYPE_LOGGING_KEY, retrievalType)
}

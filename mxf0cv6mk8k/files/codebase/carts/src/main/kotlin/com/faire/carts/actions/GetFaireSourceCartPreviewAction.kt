package com.faire.carts.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.producers.GetFaireSourceCartPreviewResponseProducerGraph
import com.faire.carts.v2.CartRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.carts.GetFaireSourceCartPreviewResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
@OpenForTesting
internal class GetFaireSourceCartPreviewAction @Inject internal constructor(
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val sessionDataProvider: SessionDataProvider,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val getFaireSourceCartPreviewResponseProducerGraph: GetFaireSourceCartPreviewResponseProducerGraph,
    private val validatedGetCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val settings: Settings,
) : WebAction {

    @EndpointPriority(Priority.CRITICAL)
    @Get("/api/v2/carts/faire-source-cart-preview")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @Docs("Retrieves Faire Source cart information required to display the cart preview card.")
    fun getFaireSourceCartPreview(
        // If the query/filters do not match any contents of the cart, the preview will be empty and the card can be hidden.
        @QueryParam("query") query: String?,
        @QueryParam("filter_brand_carts_by_keys") filterBrandCartsByKeys: List<String>?,
    ): GetFaireSourceCartPreviewResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailer = actionScopedCartRetailer.get()
        if (!faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailer.token)) {
            throw notFound()
        }
        CartFilters.validateFilterKeyPrefixesAndStructure(filterBrandCartsByKeys.orEmpty().toSet())

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)

        val areCartFilterImprovementsEnabled = retailerSessionData
            ?.let { settings.get(it, ENABLE_CART_FILTER_IMPROVEMENTS_260202) }
            ?: false
        val isOnSaleCartPrioritizationEnabled = retailerSessionData
            ?.let { settings.get(it, ENABLE_ON_SALE_CART_PRIORITIZATION_261202) }
            ?: false

        val onSaleFilterKey = CartFilters.buildOptionKey(CartFilters.SALE_PREFIX, CartFilters.ON_SALE_VALUE)
        val enabledFilterKeys = filterBrandCartsByKeys.orEmpty().filter { key ->
            areCartFilterImprovementsEnabled ||
                (isOnSaleCartPrioritizationEnabled && key.equals(onSaleFilterKey, ignoreCase = true)) ||
                CartFilters.CART_FILTER_IMPROVEMENTS_KEY_PREFIXES.none { key.startsWith(it, ignoreCase = true) }
        }

        /**
         * Minimum reached filter is handled separately because it is applied to the entire Faire Source cart, not just individual brands.
         */
        val filterKeys = enabledFilterKeys.filterNot { it.startsWith(CartFilters.MINIMUM_REACHED_PREFIX, ignoreCase = true) }.toSet()
        val minimumReachedFilterApplied = enabledFilterKeys.any { it.startsWith(CartFilters.MINIMUM_REACHED_PREFIX, ignoreCase = true) }

        val isSaveForLaterEnabled = retailerSessionData?.let {
            settings.get(it, ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203)
        } ?: false

        // Adds sorting so that product images match ordering of brands in the Faire Source cart
        val sortBrandCartsBy = buildList {
            if (isSaveForLaterEnabled) add(BrandCartsSortBy.STATE)
            add(BrandCartsSortBy.LAST_ITEM_ADDED_AT)
        }

        val validatedGetCartRequest = validatedGetCartRequestValidator.validateFaireSourceCartPreviewRequest(
            retailer = retailer,
            query = query,
            filterBrandCartsByKeys = filterKeys,
            sortBrandCartsBy = sortBrandCartsBy,
        ) ?: return GetFaireSourceCartPreviewResponse()
        return getFaireSourceCartPreviewResponseProducerGraph.produce(retailer, validatedGetCartRequest, minimumReachedFilterApplied)
    }
}

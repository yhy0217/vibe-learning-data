package com.faire.layout.actions

import com.faire.capabilities.AiToolsServiceAccountChecker
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Batch-fetches products and brands for Retailer Assistant under a 3-class MECE visibility and
 * purchase-eligibility contract enforced server-side in layout:
 * 1. Visible and purchasable: returned in `productsByToken` / `brandsByToken`.
 * 2. Visible, exclusivity-only (`BLOCKED`, `ZIPCODE_BLOCKED`): returned in `productsByToken` /
 *    `brandsByToken` with `brand.exclusivity.blockingState` populated, matching faire.com's
 *    dismissible "Browse products" modal.
 * 3. Invisible (`hiddenOrUnknownProductTokens` / `hiddenOrUnknownBrandTokens`): dropped before any
 *    payload leaves layout, covering inactive/internal brands, unpublished/delisted/0-option/
 *    hidden-preorder products, all non-dismissible brand restrictions (including `FaireEmployeeBrand`
 *    for non-employee retailers, dropping the brand and all its products even when also
 *    exclusivity-blocked), and all non-dismissible product restrictions (without leaking unrequested
 *    parent brands).
 */
@Singleton
@TagProductArea(ProductArea.AI_TOOLS)
@OpenForTesting
internal class BatchFetchRetailerAssistantProductsAndBrandsAction @Inject constructor(
    private val aiToolsServiceAccountChecker: AiToolsServiceAccountChecker,
    private val retailerAssistantProductsAndBrandsService: RetailerAssistantProductsAndBrandsService,
) : WebAction {
    @Post("/api/v3/layout/retailer-assistant-products-and-brands/batch-fetch")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.VIEW_PRODUCT])
    @EndpointPriority(Priority.EXTRA_LOW)
    @EnableInputValidation
    @DoNotLogRequest
    fun batchFetchRetailerAssistantProductsAndBrands(
        @RequestBody request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val retailerToken = aiToolsServiceAccountChecker.requireAiToolsRetailerSession()
        return retailerAssistantProductsAndBrandsService.batchFetch(request, retailerToken)
    }
}

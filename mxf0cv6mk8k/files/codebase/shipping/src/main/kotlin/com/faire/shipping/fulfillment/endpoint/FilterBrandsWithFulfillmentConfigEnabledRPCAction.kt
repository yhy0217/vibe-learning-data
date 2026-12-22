package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcRequest
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcResponse
import com.faire.shipping.proto.FulfillmentRPCServiceApisFilterBrandsWithFulfillmentConfigEnabledBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class FilterBrandsWithFulfillmentConfigEnabledRPCAction @Inject constructor(
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
) : WebAction, FulfillmentRPCServiceApisFilterBrandsWithFulfillmentConfigEnabledBlockingServer {

    @BackendAccess
    @LogResponse
    @LogRequest
    override fun FilterBrandsWithFulfillmentConfigEnabled(
        request: FilterBrandsWithFulfillmentConfigEnabledRpcRequest,
    ): FilterBrandsWithFulfillmentConfigEnabledRpcResponse {
        requireRequest(request.brandTokens.isNotEmpty()) { "brandTokens must not be empty" }
        requireRequestNotNull(request.fulfillmentVendor) { "fulfillmentVendor must not be null" }
        requireRequestNotNull(request.configType) { "configType must not be null" }

        val brandTokens = request.brandTokens.mapToSet { it.toToken<BRAND>() }
        val enabledBrandTokens = fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(
            brandTokens = brandTokens,
            fulfillmentVendor = request.fulfillmentVendor!!,
            configType = request.configType!!,
        )

        return FilterBrandsWithFulfillmentConfigEnabledRpcResponse(
            enabledBrandTokens = enabledBrandTokens.map { it.id },
        )
    }
}

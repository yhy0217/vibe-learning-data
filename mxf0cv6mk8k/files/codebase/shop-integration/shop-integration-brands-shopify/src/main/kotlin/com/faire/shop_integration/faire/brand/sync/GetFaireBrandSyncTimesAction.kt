package com.faire.shop_integration.faire.brand.sync

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.GetSyncTimesRequest
import com.faire.shop_integration.GetSyncTimesResponse
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerConfig
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherConfig
import com.faire.shop_integration.link.brand.BrandSyncTimesService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

// We could replace this with annotations and guice bindings
private val FAIRE_SYNC_CONFIGS = listOf(
    // Order
    FaireBrandOrderPullerConfig,
    // Inventory
    FaireBrandInventoryPusherConfig,
    // Fulfillment sync
    FaireBrandFulfillmentPusherConfig,
)

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetFaireBrandSyncTimesAction @Inject constructor(
    private val brandSyncTimesService: BrandSyncTimesService,
) : WebAction {

    @Post("$BRAND_ADMIN_URL_ROOT/faire")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    @LogRequest
    fun getSyncTimes(
        @RequestBody request: GetSyncTimesRequest,
    ): GetSyncTimesResponse {
        val brandToken = request.token ?: throw BadRequestException("token is required")
        val syncTimes = brandSyncTimesService.getFaireSyncTimes(brandToken, FAIRE_SYNC_CONFIGS)

        return GetSyncTimesResponse(syncTimesByIdentifier = syncTimes.associateBy { it.uniqueIdentifierName!! })
    }
}

package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.GetDefaultInboundShipmentFulfillmentCenterResponse
import com.faire.shipping.fulfillment.service.InboundShipmentFulfillmentCenterReader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class GetDefaultInboundShipmentFulfillmentCenterAction @Inject constructor(
    private val inboundShipmentFulfillmentCenterReader: InboundShipmentFulfillmentCenterReader,
) : WebAction {

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/inbound-shipments/get-default-fulfillment-center")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @LogRequest
    fun getDefaultFulfillmentCenter(): GetDefaultInboundShipmentFulfillmentCenterResponse {
        val fulfillmentCenter = inboundShipmentFulfillmentCenterReader.findDefaultOrNull()
            ?: throw ApiException.notFound(message = "No active default inbound fulfillment center is configured")
        return GetDefaultInboundShipmentFulfillmentCenterResponse(
            fulfillmentCenter = fulfillmentCenter,
        )
    }
}

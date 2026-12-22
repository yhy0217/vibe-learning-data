package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.api.DoNotMarkAsUnused
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipping.fulfillment.service.FulfillmentCenterCreator
import com.faire.shipping.proto.CreateShipbobFulfillmentCenterRequest
import com.faire.shipping.proto.CreateShipbobFulfillmentCenterResponse
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class CreateShipbobFulfillmentCenterAdminAction @Inject constructor(
    private val fulfillmentCenterCreator: FulfillmentCenterCreator,
) : WebAction {

    @Post("/api/v3/shipping/admin/fulfillment/shipbob-fulfillment-centers")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.LOW)
    @EnableInputValidation
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.INFREQUENTLY_USED_ONE_YEAR)
    @DoNotLogRequest
    fun createShipbobFulfillmentCenter(
        @RequestBody request: CreateShipbobFulfillmentCenterRequest,
    ): CreateShipbobFulfillmentCenterResponse {
        val fulfillmentCenter = fulfillmentCenterCreator.createIfAbsent(
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            vendorFulfillmentCenter = CreateShipbobFulfillmentCenterRequestValidator.validateAndNormalize(request),
        )
        return CreateShipbobFulfillmentCenterResponse(
            fulfillmentCenterToken = fulfillmentCenter.token.id,
            addressToken = fulfillmentCenter.addressToken?.id,
            shipbobFulfillmentCenterId = fulfillmentCenter.externalFulfillmentCenterId,
            displayName = fulfillmentCenter.displayName,
            created = fulfillmentCenter.created,
        )
    }
}

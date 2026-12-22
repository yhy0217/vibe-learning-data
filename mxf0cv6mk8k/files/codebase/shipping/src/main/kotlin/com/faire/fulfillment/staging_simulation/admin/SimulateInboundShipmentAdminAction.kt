package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.ApiException
import com.faire.api.DoNotMarkAsUnused
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.toTokenOrNull
import com.faire.core.common.OperationalDoc
import com.faire.core.env.Env
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.fulfillment.staging_simulation.SimulateInboundShipmentService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.ListInboundShipmentsRequest
import com.faire.shipping.fulfillment.endpoint.InboundShipmentListRequestConverter
import com.faire.shipping.proto.SimulateInboundShipmentRequest
import com.faire.shipping.proto.SimulatedInboundShipmentItemsResponse
import com.faire.shipping.proto.SimulatedInboundShipmentStatus
import com.faire.shipping.proto.SimulatedInboundShipmentsResponse
import com.faire.validation.annotations.EnableInputValidation
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val PATH = "/api/v3/shipping/admin/fulfillment/simulate-inbound-shipment"
private const val MAX_QUERY_LENGTH = 150

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class SimulateInboundShipmentAdminAction @Inject constructor(
    private val env: Env,
    private val simulator: SimulateInboundShipmentService,
) : WebAction {
    @OperationalDoc(
        purpose = "Lists a brand's inbound shipments for the non-production ShipBob simulator.",
        failureImpact = "Admins cannot browse inbound shipments to simulate. Brand Portal is unaffected.",
    )
    @Get("$PATH/list")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    fun list(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
        @QueryParam("page_number") pageNumber: Int? = null,
        @QueryParam("query") query: String? = null,
    ): SimulatedInboundShipmentsResponse {
        requireNotProduction()
        requireRequest(query == null || query.length <= MAX_QUERY_LENGTH) { "Inbound shipment query is too long" }
        val request = ListInboundShipmentsRequest(
            query = query,
            paginationData = RequestPaginationData(pageNumber = pageNumber?.toLong()),
        )
        return simulator.list(
            filter = InboundShipmentListRequestConverter.toFilter(brandToken, request),
            sort = InboundShipmentListRequestConverter.toSort(request),
            page = InboundShipmentListRequestConverter.toPage(request),
        )
    }

    @OperationalDoc(
        purpose = "Lists active items for one inbound shipment in the non-production ShipBob simulator.",
        failureImpact = "Admins cannot choose item quantities for simulated completion.",
    )
    @Get("$PATH/items")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    fun items(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
        @QueryParam("inbound_shipment_token") inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        @QueryParam("after_item_token") afterItemToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>? = null,
    ): SimulatedInboundShipmentItemsResponse {
        requireNotProduction()
        return simulator.items(brandToken, inboundShipmentToken, afterItemToken)
    }

    @OperationalDoc(
        purpose = "Changes the ShipBob status of one inbound shipment in non-production Faire.",
        failureImpact = "Admins cannot test the corresponding Brand Portal status.",
    )
    @Post(PATH)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_PRODUCT_INVENTORY])
    @EndpointPriority(Priority.LOW)
    @EnableInputValidation
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @LogRequest
    fun simulate(@RequestBody request: SimulateInboundShipmentRequest): SimulatedInboundShipmentStatus {
        requireNotProduction()
        val brandToken = requireRequestNotNull(request.brandToken?.toTokenOrNull<BRAND>()) {
            "A valid brand token is required"
        }
        val shipmentToken = requireRequestNotNull(request.inboundShipmentToken?.toTokenOrNull<FULFILLMENT_INBOUND_SHIPMENT>()) {
            "A valid inbound shipment token is required"
        }
        val status = requireRequestNotNull(ShipbobReceivingStatus.fromVendorValue(request.vendorStatus)) {
            "A supported ShipBob receiving status is required"
        }
        requireRequest(status == ShipbobReceivingStatus.COMPLETED || request.itemQuantities.isEmpty()) {
            "Setting quantities requires the Completed status"
        }
        val quantities = request.itemQuantities.associate { item ->
            val token = requireRequestNotNull(item.inboundShipmentItemToken?.toTokenOrNull<FULFILLMENT_INBOUND_SHIPMENT_ITEM>()) {
                "A valid inbound shipment item token is required"
            }
            token to requireRequestNotNull(item.quantity?.takeIf { it >= 0 }) { "Quantity must be non-negative" }
        }
        requireRequest(quantities.size == request.itemQuantities.size) { "Duplicate inbound shipment item" }
        return simulator.simulate(brandToken, shipmentToken, status, quantities)
    }

    private fun requireNotProduction() {
        if (env.isProduction) {
            throw ApiException.forbidden("This endpoint is not available in production")
        }
    }
}

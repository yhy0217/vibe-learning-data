package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.filestream.FileHelpers
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.GetInboundShipmentResponse
import com.faire.proto.shipping.GetInboundShipmentStatusCountsResponse
import com.faire.proto.shipping.ListInboundShipmentsRequest
import com.faire.proto.shipping.ListInboundShipmentsResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDetailsReader
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentListReader
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentReceivingLabelsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentStatusCounter
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
@OpenForTesting
internal class InboundShipmentsReadAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val fulfillmentInboundShipmentListReader: FulfillmentInboundShipmentListReader,
    private val fulfillmentInboundShipmentDetailsReader: FulfillmentInboundShipmentDetailsReader,
    private val fulfillmentInboundShipmentStatusCounter: FulfillmentInboundShipmentStatusCounter,
    private val fulfillmentInboundShipmentReceivingLabelsFetcher: FulfillmentInboundShipmentReceivingLabelsFetcher,
) : WebAction {

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/list")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun listInboundShipments(
        @RequestBody request: ListInboundShipmentsRequest,
    ): ListInboundShipmentsResponse {
        return fulfillmentInboundShipmentListReader.list(
            filter = InboundShipmentListRequestConverter.toFilter(requireBrandToken(), request),
            sort = InboundShipmentListRequestConverter.toSort(request),
            page = InboundShipmentListRequestConverter.toPage(request),
        )
    }

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/inbound-shipments/get")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @LogRequest
    fun getInboundShipment(
        @QueryParam("inbound_shipment_token") inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): GetInboundShipmentResponse {
        val inboundShipment = fulfillmentInboundShipmentDetailsReader.findOrNull(
            brandToken = requireBrandToken(),
            inboundShipmentToken = inboundShipmentToken,
        ) ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
        return GetInboundShipmentResponse(inboundShipment = inboundShipment)
    }

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/inbound-shipments/get-receiving-labels")
    @ResponseContentType(ExtraMediaTypes.APPLICATION_PDF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @LogRequest
    fun getInboundShipmentReceivingLabels(
        @QueryParam("inbound_shipment_token") inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): Response<ResponseBody> {
        val receivingLabelsPdf = fulfillmentInboundShipmentReceivingLabelsFetcher.fetch(
            brandToken = requireBrandToken(),
            inboundShipmentToken = inboundShipmentToken,
        )
        return FileHelpers.writeFileResponse(
            lambda = { write(receivingLabelsPdf.pdfBytes) },
            filename = receivingLabelsPdf.fileName,
        )
    }

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/inbound-shipments/status-counts")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @LogRequest
    fun getInboundShipmentStatusCounts(): GetInboundShipmentStatusCountsResponse {
        return fulfillmentInboundShipmentStatusCounter.count(requireBrandToken())
    }

    private fun requireBrandToken(): Token<BRAND> = sessionDataProvider.getOrThrow().brandToken
        ?: throw ApiException.forbidden("Must be a brand session")
}

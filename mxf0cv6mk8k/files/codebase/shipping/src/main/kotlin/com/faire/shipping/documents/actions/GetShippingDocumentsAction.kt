package com.faire.shipping.documents.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.GetShipmentDocumentsResponse
import com.faire.proto.shipping.GetShipmentDocumentsResponse.ShipmentDocumentSummary
import com.faire.shipments.documents.ShipmentDocumentService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.persistence.BrandOrderOwnerRouter
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@TagProductArea(ProductArea.SHIPPING)
@Singleton
@OpenForTesting
internal class GetShippingDocumentsAction @Inject constructor(
    private val shipmentDocumentService: ShipmentDocumentService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val brandOrderOwnerRouter: BrandOrderOwnerRouter,
) : WebAction {

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/v2/shipment/documents")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    fun getShippingDocuments(
        @QueryParam("brand_order_token") brandOrderToken: Token<BRAND_ORDER>,
    ): GetShipmentDocumentsResponse {
        brandOrderOwnerRouter.routeByBrandOrderOwner(brandOrderToken)

        shippingOwnershipVerifier.verifyOrderOwnership(brandOrderToken)

        val documents = shipmentDocumentService.getDocumentsForBrandOrder(brandOrderToken)

        return GetShipmentDocumentsResponse(
            documents = documents.map { document ->
                ShipmentDocumentSummary(
                    token = document.token,
                    type = document.type,
                )
            },
        )
    }
}

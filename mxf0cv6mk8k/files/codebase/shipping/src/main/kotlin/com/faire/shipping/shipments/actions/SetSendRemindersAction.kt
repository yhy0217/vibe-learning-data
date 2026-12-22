package com.faire.shipping.shipments.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.api.SetSendRemindersRequest
import com.faire.proto.shipping.api.SetSendRemindersResponse
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Shipping-service equivalent of `ShipmentApiV3.setSendReminders` (monolith,
 * `POST /api/v3/shipments/{shipment_token}/set-send-reminders`).
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class SetSendRemindersAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction {

    @Post("/api/v3/shipping/shipments/{shipment_token}/set-send-reminders")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.SET_SEND_REMINDERS])
    @LogRequest
    fun setSendReminders(
        @PathParam("shipment_token") shipmentToken: Token<SHIPMENT>,
        @RequestBody request: SetSendRemindersRequest,
    ): SetSendRemindersResponse {
        // Route the DbShippingShipment update to the shipment owner's database before any DB access.
        shipmentOwnerRouter.routeByShipmentOwner(shipmentToken)
        return transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            dbShipment.sendReminders = request.enableReminders ?: false
            session.update(dbShipment)
            SetSendRemindersResponse(shipment = dbShipment.toPartialWireShipment())
        }
    }
}

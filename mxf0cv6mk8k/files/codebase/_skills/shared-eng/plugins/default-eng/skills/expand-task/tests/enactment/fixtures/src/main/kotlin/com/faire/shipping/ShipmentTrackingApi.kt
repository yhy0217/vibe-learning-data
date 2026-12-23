package com.faire.shipping

import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.QueryParam

@Path("/api/shipping/tracking")
class ShipmentTrackingApi(
    private val shipmentService: ShipmentService,
) {
    @GET
    @Path("/status")
    fun getStatus(@QueryParam("shipmentToken") shipmentToken: String): ShipmentStatusResponse {
        return shipmentService.getStatus(shipmentToken)
    }
}

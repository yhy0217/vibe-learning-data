package com.faire.shipping

class ShipmentService {
    fun getStatus(shipmentToken: String): ShipmentStatusResponse {
        return ShipmentStatusResponse(status = "DELIVERED")
    }
}

data class ShipmentStatusResponse(val status: String)

package com.faire.shipping

import org.junit.jupiter.api.Test

class ShipmentTrackingApiTest {
    @Test
    fun `getStatus returns delivered`() {
        val api = ShipmentTrackingApi(ShipmentService())
        val result = api.getStatus("shp_abc123")
        assert(result.status == "DELIVERED")
    }
}

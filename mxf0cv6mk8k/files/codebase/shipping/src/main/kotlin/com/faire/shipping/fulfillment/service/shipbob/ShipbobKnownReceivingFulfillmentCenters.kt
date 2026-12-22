package com.faire.shipping.fulfillment.service.shipbob

import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFulfillmentCenterResponse

internal object ShipbobKnownReceivingFulfillmentCenters {
    val FULFILLMENT_CENTERS: List<FulfillmentInboundShipmentFulfillmentCenterResponse> = listOf(
        FulfillmentInboundShipmentFulfillmentCenterResponse(
            externalId = "107",
            name = "US (IL) Midwest Hub 1",
            address1 = "400 Smoke Tree Plaza",
            address2 = "Suite 100",
            city = "North Aurora",
            country = "US",
            email = "support@shipbob.com",
            phoneNumber = "8444744726",
            state = "IL",
            timezone = "Central Standard Time",
            zipCode = "60542",
        ),
        FulfillmentInboundShipmentFulfillmentCenterResponse(
            externalId = "319",
            name = "US (IL) Midwest Hub 2",
            address1 = "1998 Melissa Lane",
            address2 = "Suite 180",
            city = "Aurora",
            country = "US",
            email = "support@shipbob.com",
            phoneNumber = "8444744726",
            state = "IL",
            timezone = "Central Standard Time",
            zipCode = "60506",
        ),
        FulfillmentInboundShipmentFulfillmentCenterResponse(
            externalId = "224",
            name = "Bolingbrook 3 (IL)",
            address1 = "250 E Old Chicago Drive",
            address2 = null,
            city = "Bolingbrook",
            country = "US",
            email = "support@shipbob.com",
            phoneNumber = "8444744726",
            state = "IL",
            timezone = "Central Standard Time",
            zipCode = "60440",
        ),
        FulfillmentInboundShipmentFulfillmentCenterResponse(
            externalId = "289",
            name = "Elwood 2 (IL)",
            address1 = "21705 W Mississippi St",
            address2 = null,
            city = "Elwood",
            country = "US",
            email = "support@shipbob.com",
            phoneNumber = "8444744726",
            state = "IL",
            timezone = "Central Standard Time",
            zipCode = "60421",
        ),
    )
}

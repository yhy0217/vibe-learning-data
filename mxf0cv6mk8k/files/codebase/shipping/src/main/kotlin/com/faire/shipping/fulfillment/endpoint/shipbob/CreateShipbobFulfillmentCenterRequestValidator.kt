package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.address.Country
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.trimToNull
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFulfillmentCenterResponse
import com.faire.shipping.proto.CreateShipbobFulfillmentCenterRequest

private const val MAX_SHIPBOB_FULFILLMENT_CENTER_ID_LENGTH = 64

internal object CreateShipbobFulfillmentCenterRequestValidator {
    fun validateAndNormalize(
        request: CreateShipbobFulfillmentCenterRequest,
    ): FulfillmentInboundShipmentFulfillmentCenterResponse {
        val shipbobFulfillmentCenterId = requireNonBlank(
            fieldName = "shipbobFulfillmentCenterId",
            value = request.shipbobFulfillmentCenterId,
        )
        requireRequest(shipbobFulfillmentCenterId.length <= MAX_SHIPBOB_FULFILLMENT_CENTER_ID_LENGTH) {
            "shipbobFulfillmentCenterId must not exceed $MAX_SHIPBOB_FULFILLMENT_CENTER_ID_LENGTH characters"
        }
        requireRequest(shipbobFulfillmentCenterId.all { it.isDigit() }) {
            "shipbobFulfillmentCenterId must contain only digits"
        }

        val address = requireRequestNotNull(request.address) { "address is required" }
        val country = requireNonBlank(fieldName = "address.country", value = address.country)
        requireRequest(Country.fromIsoCode(country) != null) {
            "address.country must be a valid ISO 3166 alpha-3 code"
        }

        return FulfillmentInboundShipmentFulfillmentCenterResponse(
            externalId = shipbobFulfillmentCenterId,
            name = requireNonBlank(fieldName = "address.name", value = address.name),
            address1 = requireNonBlank(fieldName = "address.address1", value = address.address1),
            address2 = address.address2?.trimToNull(),
            city = requireNonBlank(fieldName = "address.city", value = address.city),
            country = country,
            email = null,
            phoneNumber = address.phoneNumber?.trimToNull(),
            state = requireNonBlank(fieldName = "address.state", value = address.state),
            timezone = address.timeZone?.trimToNull(),
            zipCode = requireNonBlank(fieldName = "address.postalCode", value = address.postalCode),
        )
    }

    private fun requireNonBlank(fieldName: String, value: String?): String =
        requireRequestNotNull(value?.trimToNull()) { "$fieldName is required" }
}

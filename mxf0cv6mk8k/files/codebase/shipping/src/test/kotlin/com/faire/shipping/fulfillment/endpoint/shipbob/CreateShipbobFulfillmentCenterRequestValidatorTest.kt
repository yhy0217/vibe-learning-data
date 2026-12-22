package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFulfillmentCenterResponse
import com.faire.shipping.proto.CreateShipbobFulfillmentCenterRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

private val VALID_ADDRESS = Address(
    name = "US (IL) Midwest Hub 1",
    address1 = "400 Smoke Tree Plaza",
    city = "North Aurora",
    state = "IL",
    postalCode = "60542",
    country = "USA",
    timeZone = "Central Standard Time",
    phoneNumber = "8444744726",
)

private val VALID_REQUEST = CreateShipbobFulfillmentCenterRequest(
    shipbobFulfillmentCenterId = "81",
    address = VALID_ADDRESS,
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class CreateShipbobFulfillmentCenterRequestValidatorTest {
    @Test
    fun `validateAndNormalize trims fields and maps the request to a vendor fulfillment center`() {
        val vendorFulfillmentCenter = CreateShipbobFulfillmentCenterRequestValidator.validateAndNormalize(
            VALID_REQUEST.copy(shipbobFulfillmentCenterId = " 81 ", address = VALID_ADDRESS.copy(address2 = "  ")),
        )

        assertThat(vendorFulfillmentCenter).isEqualTo(
            FulfillmentInboundShipmentFulfillmentCenterResponse(
                externalId = VALID_REQUEST.shipbobFulfillmentCenterId!!,
                name = VALID_ADDRESS.name,
                address1 = VALID_ADDRESS.address1,
                address2 = null,
                city = VALID_ADDRESS.city,
                country = VALID_ADDRESS.country,
                email = null,
                phoneNumber = VALID_ADDRESS.phoneNumber,
                state = VALID_ADDRESS.state,
                timezone = VALID_ADDRESS.timeZone,
                zipCode = VALID_ADDRESS.postalCode,
            ),
        )
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("invalidRequests")
    fun `validateAndNormalize rejects requests that would fail fulfillment center creation`(
        request: CreateShipbobFulfillmentCenterRequest,
        expectedMessage: String,
    ) {
        assertThatThrownBy {
            CreateShipbobFulfillmentCenterRequestValidator.validateAndNormalize(request)
        }.isBadRequest(expectedMessage)
    }

    companion object {
        @JvmStatic
        fun invalidRequests(): Stream<Arguments> = Stream.of(
            Arguments.of(
                VALID_REQUEST.copy(shipbobFulfillmentCenterId = "hub-81"),
                "shipbobFulfillmentCenterId must contain only digits",
            ),
            Arguments.of(VALID_REQUEST.copy(address = null), "address is required"),
            Arguments.of(withAddress(VALID_ADDRESS.copy(name = " ")), "address.name is required"),
            Arguments.of(withAddress(VALID_ADDRESS.copy(address1 = "  ")), "address.address1 is required"),
            Arguments.of(withAddress(VALID_ADDRESS.copy(postalCode = "")), "address.postalCode is required"),
            Arguments.of(withAddress(VALID_ADDRESS.copy(state = null)), "address.state is required"),
            Arguments.of(
                withAddress(VALID_ADDRESS.copy(country = "XXX")),
                "address.country must be a valid ISO 3166 alpha-3 code",
            ),
        )
    }
}

private fun withAddress(address: Address): CreateShipbobFulfillmentCenterRequest =
    VALID_REQUEST.copy(address = address)

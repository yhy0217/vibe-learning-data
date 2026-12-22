package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobBrandOrderShipmentGateTest {

    @Test
    fun `refuses shipment creation for canceled and past-ship-point states`() {
        assertThat(ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(BrandOrder.State.CANCELED)).isTrue()
        assertThat(ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(BrandOrder.State.SHIPPED)).isTrue()
        assertThat(ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(BrandOrder.State.SHIPPED_WAITING_ON_CARRIER_DATA)).isTrue()
        assertThat(ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(BrandOrder.State.DELIVERED)).isTrue()
        assertThat(ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(BrandOrder.State.PROCESSING)).isFalse()
    }

    @Test
    fun `detects existing FBF shipment update rejection from backend ApiException`() {
        val exception = ApiException.externalException(
            statusCode = 400,
            message = """internal request failed with statusCode: 400 and message {"status_code":400,""" +
                """"status_type":"Bad Request",""" +
                """"message":"Updates not allowed to existing FBF shipments - [null]",""" +
                """"entity_tokens":[]}""",
        )

        assertThat(ShipbobBrandOrderShipmentGate.isExistingShipmentUpdateRejection(exception)).isTrue()
    }

    @Test
    fun `does not treat unrelated failures as existing FBF shipment update rejection`() {
        val unableToUpdate = ApiException.externalException(
            statusCode = 400,
            message = "Unable to update shipments for this order",
        )
        val canceledRejection = ApiException.externalException(
            statusCode = 400,
            message = "Cannot create or update shipment for canceled brand order [token=bo_abc]",
        )
        val serverError = ApiException.externalException(
            statusCode = 500,
            message = "Updates not allowed to existing FBF shipments - [null]",
        )

        assertThat(ShipbobBrandOrderShipmentGate.isExistingShipmentUpdateRejection(unableToUpdate)).isFalse()
        assertThat(ShipbobBrandOrderShipmentGate.isExistingShipmentUpdateRejection(canceledRejection)).isFalse()
        assertThat(ShipbobBrandOrderShipmentGate.isExistingShipmentUpdateRejection(serverError)).isFalse()
    }

    @Test
    fun `detects tracking code in use rejection from backend ApiException`() {
        val exception = ApiException.externalException(
            statusCode = 400,
            message = """internal request failed with statusCode: 400 and message {"status_code":400,""" +
                """"status_type":"Bad Request",""" +
                """"message":"The tracking code \"1Z999\" was used for another order, """ +
                """please use a different tracking code.",""" +
                """"entity_tokens":[]}""",
        )

        assertThat(ShipbobBrandOrderShipmentGate.isTrackingCodeInUseRejection(exception)).isTrue()
    }

    @Test
    fun `does not treat unrelated failures as tracking code in use rejection`() {
        val existingShipmentUpdate = ApiException.externalException(
            statusCode = 400,
            message = "Updates not allowed to existing FBF shipments - [null]",
        )
        val serverError = ApiException.externalException(
            statusCode = 500,
            message = "The tracking code \"1Z999\" was used for another order, please use a different tracking code.",
        )

        assertThat(ShipbobBrandOrderShipmentGate.isTrackingCodeInUseRejection(existingShipmentUpdate)).isFalse()
        assertThat(ShipbobBrandOrderShipmentGate.isTrackingCodeInUseRejection(serverError)).isFalse()
    }

    @Test
    fun `detects backend brand order state shipment creation rejection`() {
        val stateRejection = ApiException.externalException(
            statusCode = 400,
            message = "FBF shipment creation refused for brand order bo_abc in state CANCELED (fulfillment order fo_abc)",
        )
        val updateRejection = ApiException.externalException(
            statusCode = 400,
            message = "Updates not allowed to existing FBF shipments - [null]",
        )
        val serverError = ApiException.externalException(
            statusCode = 500,
            message = "FBF shipment creation refused for brand order bo_abc in state CANCELED (fulfillment order fo_abc)",
        )

        assertThat(ShipbobBrandOrderShipmentGate.isBrandOrderStateShipmentCreationRejection(stateRejection)).isTrue()
        assertThat(ShipbobBrandOrderShipmentGate.isBrandOrderStateShipmentCreationRejection(updateRejection)).isFalse()
        assertThat(ShipbobBrandOrderShipmentGate.isBrandOrderStateShipmentCreationRejection(serverError)).isFalse()
        assertThat(ShipbobBrandOrderShipmentGate.isExistingShipmentUpdateRejection(stateRejection)).isFalse()
    }

    @Test
    fun `detects a mixed fulfillment methods rejection without treating it as a brand order state rejection`() {
        val mixedMethods = ApiException.externalException(
            statusCode = 400,
            message = """internal request failed with statusCode: 400 and message {"status_code":400,""" +
                """"status_type":"Bad Request",""" +
                """"message":"Cannot mix fulfillment methods. Brand order contains non-FBF shipments.",""" +
                """"entity_tokens":[]}""",
        )
        val serverError = ApiException.externalException(
            statusCode = 500,
            message = "Cannot mix fulfillment methods. Brand order contains non-FBF shipments.",
        )

        assertThat(ShipbobBrandOrderShipmentGate.isMixedFulfillmentMethodsRejection(mixedMethods)).isTrue()
        assertThat(ShipbobBrandOrderShipmentGate.isMixedFulfillmentMethodsRejection(serverError)).isFalse()
        assertThat(ShipbobBrandOrderShipmentGate.isBrandOrderStateShipmentCreationRejection(mixedMethods)).isFalse()
    }
}

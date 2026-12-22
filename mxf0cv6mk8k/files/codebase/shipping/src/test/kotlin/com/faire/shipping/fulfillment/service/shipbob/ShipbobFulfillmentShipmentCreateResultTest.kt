package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.CreateResult
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.RefusalType
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.ShipmentOutcome
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobFulfillmentShipmentCreateResultTest {
    private val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()

    @Test
    fun `skips when there are no outcomes`() {
        assertThat(CreateResult.of(fulfillmentRequestToken, mapOf())).isEqualTo(
            CreateResult.Skipped(
                "No new ShipBob shipments to create for ${fulfillmentRequestToken.id}: every box is already linked",
            ),
        )
    }

    @Test
    fun `is created when any box was linked`() {
        val outcomes = mapOf(
            "101" to refused(RefusalType.BRAND_ORDER_STATE, "refused"),
            "102" to ShipmentOutcome.Linked(Token.generate<FULFILLMENT_SHIPMENT>()),
        )

        assertThat(CreateResult.of(fulfillmentRequestToken, outcomes)).isEqualTo(CreateResult.Created)
    }

    @Test
    fun `skips with the last brand order refusal when no box was linked`() {
        val outcomes = mapOf(
            "101" to refused(RefusalType.BRAND_ORDER_STATE, "in state CANCELED"),
            "102" to refused(RefusalType.BRAND_ORDER_STATE, "in state DELIVERED"),
            "103" to refused(RefusalType.TRACKING_CODE_IN_USE, "tracking code in use"),
        )

        assertThat(CreateResult.of(fulfillmentRequestToken, outcomes)).isEqualTo(
            CreateResult.Skipped(
                "Backend refused ShipBob shipment 102 for fulfillment request ${fulfillmentRequestToken.id}: " +
                    "in state DELIVERED",
            ),
        )
    }

    @Test
    fun `is created when every refusal is for a reason other than the brand order state`() {
        val outcomes = mapOf(
            "101" to refused(RefusalType.SHIPMENT_UPDATE_REJECTED, "updates not allowed"),
            "102" to refused(RefusalType.TRACKING_CODE_IN_USE, "tracking code in use"),
        )

        assertThat(CreateResult.of(fulfillmentRequestToken, outcomes)).isEqualTo(CreateResult.Created)
    }

    @Test
    fun `skips when the backend refuses a box for a brand order fulfilled outside FBF`() {
        val outcomes = mapOf(
            "101" to refused(RefusalType.FULFILLED_OUTSIDE_FBF, "Cannot mix fulfillment methods"),
        )

        assertThat(CreateResult.of(fulfillmentRequestToken, outcomes)).isEqualTo(
            CreateResult.Skipped(
                "Backend refused ShipBob shipment 101 for fulfillment request ${fulfillmentRequestToken.id}: " +
                    "Cannot mix fulfillment methods",
            ),
        )
    }

    private fun refused(type: RefusalType, message: String): ShipmentOutcome.Refused =
        ShipmentOutcome.Refused(type, ApiException.externalException(statusCode = 400, message = message))
}

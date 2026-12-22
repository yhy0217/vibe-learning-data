package com.faire.vendor.shipbob.jobs

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobWebhookTopic
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.SavedBoxDelivery
import com.faire.shipping.fulfillment.service.shipbob.createShipbobShipmentPayload
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val EXTERNAL_SHIPMENT_ID = 55555
private const val DELIVERY_DATE = "2026-11-20T15:30:00Z"

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobShipmentEventJobHandlerTest {
    private val fulfillmentShipmentEventsService = FakeFulfillmentShipmentEventsService()
    private val clock = TestClock()
    private val shipbobShipmentPushStore = mockk<ShipbobShipmentPushStore>()
    private val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
    private val handler = ShipbobShipmentEventJobHandler(
        fulfillmentShipmentEventsService,
        clock,
        shipbobShipmentPushStore,
        mockk<Transactor>(relaxed = true),
    )

    @Test
    fun `on hold without a matching shipment skips`() {
        val result = handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_ON_HOLD, referenceId = fulfillmentRequestToken.id))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getOnHoldUpdatesByToken()).isEmpty()
    }

    @Test
    fun `exception completes without a matching shipment`() {
        val result = handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_EXCEPTION, referenceId = fulfillmentRequestToken.id))

        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `canceled with no matching shipment skips`() {
        val result = handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_CANCELED))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCancelUpdatesByToken()).isEmpty()
    }

    @Test
    fun `delivered on a saved box records ShipBob's delivery date for the push to forward`() {
        givenSavedBoxDelivery(SavedBoxDelivery.MARKED)

        val result = handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_DELIVERED, deliveryDate = DELIVERY_DATE))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(fulfillmentShipmentEventsService.getDeliveredUpdatesByToken()).isEmpty()
        verify {
            shipbobShipmentPushStore.markSavedBoxDelivered(
                EXTERNAL_SHIPMENT_ID.toString(),
                DateTime.parse(DELIVERY_DATE),
            )
        }
    }

    @Test
    fun `delivered on a saved box with no delivery date records the current time`() {
        givenSavedBoxDelivery(SavedBoxDelivery.MARKED)

        handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_DELIVERED))

        verify {
            shipbobShipmentPushStore.markSavedBoxDelivered(
                EXTERNAL_SHIPMENT_ID.toString(),
                clock.currentDateTime(),
            )
        }
    }

    @Test
    fun `delivered retries later when the saved box was created while recording its delivery`() {
        givenSavedBoxDelivery(SavedBoxDelivery.ALREADY_LINKED)

        val result = handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_DELIVERED))

        assertThat(result.state.retry).isTrue()
        assertThat(result.message)
            .isEqualTo("ShipBob shipment $EXTERNAL_SHIPMENT_ID was created while recording its delivery")
        assertThat(fulfillmentShipmentEventsService.getDeliveredUpdatesByToken()).isEmpty()
    }

    @Test
    fun `delivered with no matching shipment skips`() {
        givenSavedBoxDelivery(SavedBoxDelivery.NOT_SAVED)

        val result = handler.handle(jobFor(ShipbobWebhookTopic.SHIPMENT_DELIVERED))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "No fulfillment shipment for ShipBob ${ShipbobWebhookTopic.SHIPMENT_DELIVERED.value} " +
                "shipment $EXTERNAL_SHIPMENT_ID",
        )
        assertThat(fulfillmentShipmentEventsService.getDeliveredUpdatesByToken()).isEmpty()
    }

    private fun givenSavedBoxDelivery(savedBoxDelivery: SavedBoxDelivery) {
        every {
            shipbobShipmentPushStore.markSavedBoxDelivered(EXTERNAL_SHIPMENT_ID.toString(), any())
        } returns savedBoxDelivery
    }

    private fun jobFor(
        topic: ShipbobWebhookTopic,
        deliveryDate: String? = null,
        referenceId: String? = null,
    ): ShipbobShipmentEventJob {
        return ShipbobShipmentEventJob(
            topic = topic,
            payload = createShipbobShipmentPayload(
                id = EXTERNAL_SHIPMENT_ID,
                deliveryDate = deliveryDate,
                referenceId = referenceId,
            ),
        )
    }
}

package com.faire.shipping

import com.faire.address.Country
import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentsPurchasedWithDocumentBatchEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentsPurchasedWithDocumentBatchEventConsumerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `ShipmentsPurchasedWithDocumentBatchEvent is published successfully`() {
        val event = ShipmentsPurchasedWithDocumentBatchEvent(
            shipmentTokens = listOf(),
            shipFromCountry = Country.USA,
            carrier = ShipmentCarrier.FEDEX,
            shipmentDocumentBatchToken = Token.generate(),
            expectedShipDate = clock.currentDateTime(),
        )

        eventBus.simulatePublish(event)

        assertThat(eventBus.publishedEvents().singleOrNull { it is ShipmentsPurchasedWithDocumentBatchEvent })
            .isNotNull()
    }
}

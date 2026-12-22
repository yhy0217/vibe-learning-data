package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
import com.faire.proto.data.ShipmentState.State
import com.faire.proto.data.ShipmentState.State.IN_TRANSIT
import com.faire.proto.data.ShipmentState.State.NEW
import com.faire.proto.data.ShipmentState.State.SHIPMENT_COSTS_FINALIZED
import com.faire.proto.data.ShipmentState.State.STATE_UNKNOWN
import com.faire.settings.FakeSettings
import com.faire.settings.ShippingShipmentSetting
import com.faire.settings.ShippingShipmentSetting.HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217
import com.faire.shipments.shipment_updates.RealShipmentAdvancer
import com.faire.shipping.persistence.entities.DbShippingShipment
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FAIRE_COST_MINOR = 100L
private const val SHIPMENT_ID = 1L
private const val TRACKING_CODE = "TRACK123"
private val AUTO_ADVANCED_AT = DateTime(2026, 5, 21, 14, 30, DateTimeZone.UTC)
private val EXISTING_IN_TRANSIT_AT = AUTO_ADVANCED_AT.minusHours(1)
private val SHIPMENT_TOKEN = Token.generate<SHIPMENT>()

@TagProductArea(ProductArea.SHIPPING)
internal class RealShipmentAdvancerTest {
    private val clock = TestClock(AUTO_ADVANCED_AT)
    private val session = mockk<WriteSession>()
    private val settings = FakeSettings.create(definitions = setOf(ShippingShipmentSetting))
    private val shipmentAdvancer = RealShipmentAdvancer(clock, settings)

    @BeforeEach
    fun setUp() {
        every { session.update(any<TestShipment>()) } answers { firstArg() }
    }

    @Test
    fun `advanceToCostsFinalized sets inTransitAt when shipment has no in transit timestamp`() {
        val shipment = TestShipment(state = NEW, inTransitAt = null)

        shipmentAdvancer.advanceToCostsFinalized(session, shipment)

        assertThat(shipment.state).isEqualTo(SHIPMENT_COSTS_FINALIZED)
        assertDateTimeStringEquals(shipment.inTransitAt, AUTO_ADVANCED_AT)
    }

    @Test
    fun `advanceToCostsFinalized preserves existing inTransitAt`() {
        val shipment = TestShipment(state = IN_TRANSIT, inTransitAt = EXISTING_IN_TRANSIT_AT)

        shipmentAdvancer.advanceToCostsFinalized(session, shipment)

        assertThat(shipment.state).isEqualTo(SHIPMENT_COSTS_FINALIZED)
        assertDateTimeStringEquals(shipment.inTransitAt, EXISTING_IN_TRANSIT_AT)
    }

    @Test
    fun `advanceToCostsFinalized sets state despite invalid transition when setting is off`() {
        settings.writeSingleValue(HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217, false)
        val shipment = TestShipment(state = IN_TRANSIT, inTransitAt = EXISTING_IN_TRANSIT_AT, faireCost = null)

        shipmentAdvancer.advanceToCostsFinalized(session, shipment)

        assertThat(shipment.state).isEqualTo(SHIPMENT_COSTS_FINALIZED)
    }

    @Test
    fun `advanceToCostsFinalized leaves state unchanged on invalid transition when setting is on`() {
        val shipment = TestShipment(state = IN_TRANSIT, inTransitAt = EXISTING_IN_TRANSIT_AT, faireCost = null)

        shipmentAdvancer.advanceToCostsFinalized(session, shipment)

        assertThat(shipment.state).isEqualTo(IN_TRANSIT)
    }

    @Test
    fun `advanceToCostsFinalized does not backfill inTransitAt when transition is rejected`() {
        val shipment = TestShipment(state = NEW, inTransitAt = null, faireCost = null)

        shipmentAdvancer.advanceToCostsFinalized(session, shipment)

        assertThat(shipment.state).isEqualTo(NEW)
        assertThat(shipment.inTransitAt).isNull()
        assertThat(shipment.inTransitDetectedAt).isNull()
    }

    @Test
    fun `advanceToInTransit keeps IN_TRANSIT when costs finalized transition is rejected`() {
        val shipment = TestShipment(state = NEW, inTransitAt = null, faireCost = null)

        shipmentAdvancer.advanceToInTransit(session, shipment, AUTO_ADVANCED_AT)

        assertThat(shipment.state).isEqualTo(IN_TRANSIT)
        assertDateTimeStringEquals(shipment.inTransitAt, AUTO_ADVANCED_AT)
    }

    @Test
    fun `advanceToDelivered stops at IN_TRANSIT when costs finalized transition is rejected`() {
        val shipment = TestShipment(state = NEW, inTransitAt = null, faireCost = null)

        shipmentAdvancer.advanceToDelivered(session, shipment, AUTO_ADVANCED_AT)

        assertThat(shipment.state).isEqualTo(IN_TRANSIT)
    }

    @Test
    fun `advanceToInTransit from STATE_UNKNOWN finalizes costs`() {
        val shipment = TestShipment(state = STATE_UNKNOWN, inTransitAt = null)

        shipmentAdvancer.advanceToInTransit(session, shipment, AUTO_ADVANCED_AT)

        assertThat(shipment.state).isEqualTo(SHIPMENT_COSTS_FINALIZED)
        assertDateTimeStringEquals(shipment.inTransitAt, AUTO_ADVANCED_AT)
    }

    private fun assertDateTimeStringEquals(actual: DateTime?, expected: DateTime) {
        assertThat(actual!!.toString()).isEqualTo(expected.toString())
    }

    private class TestShipment(
        state: State,
        inTransitAt: DateTime?,
        faireCost: Long? = FAIRE_COST_MINOR,
    ) : DbShippingShipment() {
        init {
            id = Id.of(SHIPMENT_ID)
            token = SHIPMENT_TOKEN
            this.state = state
            trackingCode = TRACKING_CODE
            fulfillmentMethod = SHIP_WITH_FAIRE
            faireCostCents = faireCost
            faireCostBrandMinor = faireCost
            if (inTransitAt != null) {
                updateInTransitAt(inTransitAt, inTransitAt)
            }
        }
    }
}

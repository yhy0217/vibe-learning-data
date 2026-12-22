package com.faire.shipments

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateTransition
import com.faire.persistence.ReadSession
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState.State
import com.faire.shipping.persistence.entities.DbShippingShipment
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val TEST_DATE_TIME = DateTime(2024, 1, 1, 0, 0, 0)

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentStateMachineTest {

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())
        TestErrorAppender.reset()
    }

    @Test
    fun `checkTransitionAndWarn from STATE_UNKNOWN`() {
        val dbShipment = createDbShipment(session, State.STATE_UNKNOWN)

        assertValidTransition(session, dbShipment, State.NEW)
        assertValidTransition(session, dbShipment, State.IN_TRANSIT)
        assertValidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)

        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.DELIVERED)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
        assertInvalidTransition(session, dbShipment, State.RETURNED)
    }

    @Test
    fun `checkTransitionAndWarn from NEW`() {
        val dbShipment = createDbShipment(session, State.NEW) {
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT
        }

        // Valid transition: NEW -> IN_TRANSIT
        assertValidTransition(session, dbShipment, State.IN_TRANSIT)
        assertValidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)

        // Invalid transitions
        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.NEW)
        assertInvalidTransition(session, dbShipment, State.DELIVERED)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
        assertInvalidTransition(session, dbShipment, State.RETURNED)

        // Transition DELIVERED is allowed for methods that do not wait for carrier data
        val dbSwfShipment = createDbShipment(session, State.NEW) {
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
        }
        assertValidTransition(session, dbSwfShipment, State.DELIVERED)
    }

    @Test
    fun `checkTransitionAndWarn from IN_TRANSIT`() {
        val dbShipment = createDbShipment(session, State.IN_TRANSIT)

        // Valid transition: IN_TRANSIT -> SHIPMENT_COSTS_FINALIZED
        assertValidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
        assertValidTransition(session, dbShipment, State.IN_TRANSIT)
        assertValidTransition(session, dbShipment, State.DELIVERED)

        // Invalid transitions
        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.NEW)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
        assertInvalidTransition(session, dbShipment, State.RETURNED)
    }

    @Test
    fun `checkTransitionAndWarn from SHIPMENT_COSTS_FINALIZED`() {
        val dbShipment = createDbShipment(session, State.SHIPMENT_COSTS_FINALIZED)

        // Valid transitions: SHIPMENT_COSTS_FINALIZED -> DELIVERED, IN_TRANSIT_RETURN, RETURNED
        assertValidTransition(session, dbShipment, State.DELIVERED)
        assertValidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
        assertValidTransition(session, dbShipment, State.RETURNED)

        // Invalid transitions
        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.NEW)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT)
        assertInvalidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
    }

    @Test
    fun `checkTransitionAndWarn from DELIVERED`() {
        val dbShipment = createDbShipment(session, State.DELIVERED)

        // DELIVERED is a terminal state - no valid transitions
        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.NEW)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT)
        assertInvalidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
        assertInvalidTransition(session, dbShipment, State.DELIVERED)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
        assertInvalidTransition(session, dbShipment, State.RETURNED)
    }

    @Test
    fun `checkTransitionAndWarn from IN_TRANSIT_RETURN`() {
        val dbShipment = createDbShipment(session, State.IN_TRANSIT_RETURN)

        // Valid transition: IN_TRANSIT_RETURN -> RETURNED
        assertValidTransition(session, dbShipment, State.RETURNED)

        // Invalid transitions
        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.NEW)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT)
        assertInvalidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
        assertInvalidTransition(session, dbShipment, State.DELIVERED)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
    }

    @Test
    fun `checkTransitionAndWarn from RETURNED`() {
        val dbShipment = createDbShipment(session, State.RETURNED)

        // RETURNED is a terminal state - no valid transitions
        assertInvalidTransition(session, dbShipment, State.STATE_UNKNOWN)
        assertInvalidTransition(session, dbShipment, State.NEW)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT)
        assertInvalidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
        assertInvalidTransition(session, dbShipment, State.DELIVERED)
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
        assertInvalidTransition(session, dbShipment, State.RETURNED)
    }

    // Entry condition tests for NEW state
    @Test
    fun `transition to NEW fails when trackingCode is not set`() {
        val dbShipment = createDbShipment(session, State.STATE_UNKNOWN) {
            every { trackingCode } returns null
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
        }
        assertInvalidTransition(session, dbShipment, State.NEW)
    }

    @Test
    fun `transition to NEW fails when reportedCost is not set for SHIP_ON_YOUR_OWN`() {
        val dbShipment = createDbShipment(session, State.STATE_UNKNOWN) {
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
            every { reportedCostBrandMinor } returns null
        }
        assertInvalidTransition(session, dbShipment, State.NEW)
    }

    // Entry condition tests for IN_TRANSIT state
    @Test
    fun `transition to IN_TRANSIT fails when inTransitAt is not set`() {
        val dbShipment = createDbShipment(session, State.NEW) {
            every { inTransitAt } returns null
        }
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT)
    }

    @Test
    fun `transition to SHIPMENT_COSTS_FINALIZED fails when faireCostCents is not set`() {
        val dbShipment = createDbShipment(session, State.IN_TRANSIT) {
            every { faireCostCents } returns null
        }
        assertInvalidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
    }

    @Test
    fun `transition to SHIPMENT_COSTS_FINALIZED fails when faireCostBrandMinor is not set`() {
        val dbShipment = createDbShipment(session, State.IN_TRANSIT) {
            every { faireCostBrandMinor } returns null
        }
        assertInvalidTransition(session, dbShipment, State.SHIPMENT_COSTS_FINALIZED)
    }

    // Entry condition tests for DELIVERED state
    @Test
    fun `transition to DELIVERED fails when deliveredAt is not set`() {
        val dbShipment = createDbShipment(session, State.SHIPMENT_COSTS_FINALIZED) {
            every { deliveredAt } returns null
        }
        assertInvalidTransition(session, dbShipment, State.DELIVERED)
    }

    // Entry condition tests for IN_TRANSIT_RETURN state
    @Test
    fun `transition to IN_TRANSIT_RETURN fails when returnedAt is not set`() {
        val dbShipment = createDbShipment(session, State.SHIPMENT_COSTS_FINALIZED) {
            every { returnedAt } returns null
        }
        assertInvalidTransition(session, dbShipment, State.IN_TRANSIT_RETURN)
    }

    // Entry condition tests for RETURNED state
    @Test
    fun `transition to RETURNED fails when returnedAt is not set`() {
        val dbShipment = createDbShipment(session, State.IN_TRANSIT_RETURN) {
            every { returnedAt } returns null
        }
        assertInvalidTransition(session, dbShipment, State.RETURNED)
    }

    @Test
    fun `transition to NEW passes with no tracking code for SHIP_ON_YOUR_OWN`() {
        val dbShipment = createDbShipment(session, State.STATE_UNKNOWN) {
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
            every { trackingCode } returns null
        }
        assertValidTransition(session, dbShipment, State.NEW)
    }

    @Test
    fun `transition to NEW passes with no tracking code for hand delivered`() {
        val dbShipment = createDbShipment(session, State.STATE_UNKNOWN) {
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
            every { handDelivered } returns true
            every { trackingCode } returns null
        }
        assertValidTransition(session, dbShipment, State.NEW)
    }

    @Test
    fun `state machine is tagged with the shipping product area`() {
        assertThat(ShipmentStateMachine.taggedProductArea).isEqualTo(ProductArea.SHIPPING)
    }

    private val session = mockk<ReadSession>()

    private fun createDbShipment(
        session: ReadSession,
        state: State,
        customizations: DbShippingShipment.() -> Unit = {},
    ): DbShippingShipment {
        return mockk<DbShippingShipment> {
            every { this@mockk.state } returns state
            every { token } returns mockk {
                every { id } returns "test_shipment_token"
            }

            // Default values that satisfy all entry conditions
            every { trackingCode } returns "TRACK123"
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
            every { reportedCostBrandMinor } returns 1000L
            every { inTransitAt } returns TEST_DATE_TIME
            every { coveredCostShownBrandMinor } returns 500L
            every { faireCostCents } returns 100L
            every { faireCostBrandMinor } returns 100L
            every { deliveredAt } returns TEST_DATE_TIME
            every { returnedAt } returns TEST_DATE_TIME
            every { handDelivered } returns false

            // Apply any test-specific customizations
            customizations()
        }
    }

    private fun assertValidTransition(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        targetState: State,
    ) {
        val result = ShipmentStateMachine.checkTransitionAndError(session, dbShipment, targetState)
        assertEquals(StateTransition.Result.Valid, result)
    }

    private fun assertInvalidTransition(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        targetState: State,
    ) {
        val result = ShipmentStateMachine.checkTransitionAndError(session, dbShipment, targetState)
        assertTrue(result is StateTransition.Result.Invalid)
        assertThat(TestErrorAppender.takeLastMessage()).contains("Invalid shipment state transition")
    }
}

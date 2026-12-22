package com.faire.shipments.shipment_updates

import com.faire.api.requireRequestNotNull
import com.faire.common.toDateTime
import com.faire.core.state_machine.StateTransition
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.faire.proto.data.ShipmentState.State.DELIVERED
import com.faire.proto.data.ShipmentState.State.IN_TRANSIT
import com.faire.proto.data.ShipmentState.State.IN_TRANSIT_RETURN
import com.faire.proto.data.ShipmentState.State.NEW
import com.faire.proto.data.ShipmentState.State.RETURNED
import com.faire.proto.data.ShipmentState.State.SHIPMENT_COSTS_FINALIZED
import com.faire.proto.data.ShipmentState.State.STATE_UNKNOWN
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217
import com.faire.shipments.ShipmentStateMachine
import com.faire.shipments.hasAlreadyBeen
import com.faire.shipments.isWaitingOnCarrierData
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.ShipmentToAdvance
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class RealShipmentAdvancer @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
) : ShipmentAdvancer {
    override fun advanceToCostsFinalized(session: WriteSession, shipment: DbShippingShipment) {
        if (shipment.state.hasAlreadyBeen(SHIPMENT_COSTS_FINALIZED)) return

        val now = clock.currentDateTime()
        val previousInTransitAt = shipment.inTransitAt
        val previousInTransitDetectedAt = shipment.inTransitDetectedAt
        if (shipment.inTransitAt == null) {
            shipment.setInTransitAt(now, now)
        }

        val transitionResult =
            ShipmentStateMachine.checkTransitionAndError(session, shipment, SHIPMENT_COSTS_FINALIZED)
        if (transitionResult !is StateTransition.Result.Valid &&
            settings.get(HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217)
        ) {
            shipment.restoreInTransit(previousInTransitAt, previousInTransitDetectedAt)
            return
        }
        shipment.state = SHIPMENT_COSTS_FINALIZED
        session.update(shipment)
    }

    override fun advanceToInTransit(
        session: WriteSession,
        shipment: DbShippingShipment,
        inTransitAt: DateTime,
    ) {
        shipment.setInTransitAt(inTransitAt, clock.currentDateTime())
        session.update(shipment)

        if (shipment.state.hasAlreadyBeen(IN_TRANSIT)) return

        val stateTransitionResult = ShipmentStateMachine.checkTransitionAndError(session, shipment, IN_TRANSIT)
        if (stateTransitionResult is StateTransition.Result.Valid) {
            shipment.state = IN_TRANSIT
        }

        if (!shipment.isWaitingOnCarrierData) {
            advanceToCostsFinalized(session, shipment)
        }

        session.update(shipment)
    }

    override fun advanceToDelivered(
        session: WriteSession,
        shipment: DbShippingShipment,
        deliveredAt: DateTime,
    ) {
        if (shipment.inTransitAt == null) {
            advanceToInTransit(session, shipment, deliveredAt)
        }

        shipment.setDeliveredAt(deliveredAt, clock.currentDateTime())
        session.update(shipment)

        if (shipment.isWaitingOnCarrierData) return

        if (!shipment.state.hasAlreadyBeen(SHIPMENT_COSTS_FINALIZED)) {
            advanceToCostsFinalized(session, shipment)
        }

        if (shipment.state.hasAlreadyBeen(DELIVERED)) return

        val transitionResult = ShipmentStateMachine.checkTransitionAndError(session, shipment, DELIVERED)
        if (transitionResult is StateTransition.Result.Valid) {
            shipment.state = DELIVERED
        }

        session.update(shipment)
    }

    override fun advance(
        session: WriteSession,
        shipment: DbShippingShipment,
        shipmentToAdvance: ShipmentToAdvance,
    ) {
        when (val targetState = shipmentToAdvance.targetState) {
            SHIPMENT_COSTS_FINALIZED -> advanceToCostsFinalized(session, shipment)
            IN_TRANSIT -> {
                val timestamp = requireRequestNotNull(shipmentToAdvance.timestampMillis) {
                    "timestampMillis is required when advancing to IN_TRANSIT"
                }.toDateTime()
                advanceToInTransit(session, shipment, timestamp)
            }
            DELIVERED -> {
                val timestamp = requireRequestNotNull(shipmentToAdvance.timestampMillis) {
                    "timestampMillis is required when advancing to DELIVERED"
                }.toDateTime()
                advanceToDelivered(session, shipment, timestamp)
            }
            STATE_UNKNOWN, NEW, IN_TRANSIT_RETURN, RETURNED, null ->
                throw IllegalArgumentException(
                    "Unsupported targetState for ShipmentAdvancer.advance: $targetState",
                )
        }
    }
}

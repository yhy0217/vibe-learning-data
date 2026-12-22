package com.faire.shipments

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.NodeBuilder
import com.faire.core.state_machine.StateMachine
import com.faire.core.state_machine.StateTransition
import com.faire.persistence.ReadSession
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.shipments.jobs.isFulfilledByBrand
import com.faire.shipping.persistence.entities.DbShippingShipment

private val logger = Logger.getLogger(ProductArea.SHIPPING_SERVICE_EXTRACTION)

@TagProductArea(ProductArea.SHIPPING)
internal object ShipmentStateMachine : StateMachine<ShipmentState.State, DbShippingShipment> by stateMachine {
    fun checkTransitionAndError(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        newState: ShipmentState.State,
    ): StateTransition.Result {
        val validationResult = checkTransition(dbShipment, newState).result
        if (validationResult is StateTransition.Result.Invalid) {
            logger.error(
                IllegalStateException(
                    "Invalid state transition from ${dbShipment.state} to $newState because " +
                        "${validationResult.error} for shipment ${dbShipment.token}",
                ),
                "Invalid shipment state transition",
                mapOf(
                    "oldState" to dbShipment.state,
                    "newState" to newState,
                    "fulfillmentMethod" to dbShipment.fulfillmentMethod,
                ),
            )
        }
        return validationResult
    }
}

private val stateMachine = StateMachine.create<ShipmentState.State, DbShippingShipment>(ShipmentStateMachine::class.java) {
    currentState { it.state }

    state(ShipmentState.State.STATE_UNKNOWN) {
        addTransition(ShipmentState.State.NEW)
        addTransition(ShipmentState.State.IN_TRANSIT)
        addTransition(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
    }

    state(ShipmentState.State.NEW) {
        newShipmentConditions()

        addTransition(ShipmentState.State.IN_TRANSIT)
        addTransition(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        addTransition(ShipmentState.State.DELIVERED) {
            addCondition("Transition to DELIVERED not permitted") { shipment ->
                shipment.fulfillmentMethod in setOf(
                    Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                    Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                )
            }
        }
    }

    state(ShipmentState.State.IN_TRANSIT) {
        inTransitConditions()

        addTransition(ShipmentState.State.IN_TRANSIT)
        addTransition(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        addTransition(ShipmentState.State.DELIVERED) {
            addCondition("Transition to DELIVERED not permitted") { shipment ->
                shipment.fulfillmentMethod in setOf(
                    Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                    Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                )
            }
        }
    }

    state(ShipmentState.State.SHIPMENT_COSTS_FINALIZED) {
        shipmentCostFinalizedConditions()

        addTransition(ShipmentState.State.DELIVERED)
        addTransition(ShipmentState.State.IN_TRANSIT_RETURN)
        addTransition(ShipmentState.State.RETURNED)
    }

    state(ShipmentState.State.DELIVERED) {
        deliveredConditions()
    }

    state(ShipmentState.State.IN_TRANSIT_RETURN) {
        returnedConditions()

        addTransition(ShipmentState.State.RETURNED)
    }

    state(ShipmentState.State.RETURNED) {
        returnedConditions()
    }
}

private fun NodeBuilder<ShipmentState.State, DbShippingShipment>.newShipmentConditions() {
    addEntryCondition("trackingCode must be set") { dbShipment ->
        dbShipment.fulfillmentMethod == Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN ||
            dbShipment.handDelivered ||
            !dbShipment.trackingCode.isNullOrBlank()
    }
    addEntryCondition("reported cost must be set") { dbShipment ->
        !dbShipment.fulfillmentMethod.isFulfilledByBrand() || dbShipment.reportedCostBrandMinor != null
    }
}

private fun NodeBuilder<ShipmentState.State, DbShippingShipment>.inTransitConditions() {
    newShipmentConditions()
    addEntryCondition("inTransitAt must be set") { it.inTransitAt != null }
}

private fun NodeBuilder<ShipmentState.State, DbShippingShipment>.shipmentCostFinalizedConditions() {
    inTransitConditions()
    addEntryCondition("Faire costs must be set") { shipment ->
        // soyo and auto-reimbursement do not require a faire cost because Faire did not pay
        shipment.fulfillmentMethod.isFulfilledByBrand() ||
            (shipment.faireCostCents != null && shipment.faireCostBrandMinor != null)
    }
}

private fun NodeBuilder<ShipmentState.State, DbShippingShipment>.deliveredConditions() {
    shipmentCostFinalizedConditions()
    addEntryCondition("deliveredAt must be set") { it.deliveredAt != null }
}

private fun NodeBuilder<ShipmentState.State, DbShippingShipment>.returnedConditions() {
    shipmentCostFinalizedConditions()
    addEntryCondition("returnedAt must be set") { it.returnedAt != null }
}

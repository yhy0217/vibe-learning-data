package com.faire.shop_integration.faire.brand.order_match

import com.faire.core.state_machine.NodeBuilder
import com.faire.core.state_machine.StateMachine
import com.faire.core.state_machine.StateTransition.Result
import com.faire.persistence.ReadSession
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState

internal object BrandOrderMatchSyncStateMachine : StateMachine<SyncState, DbFaireBrandOrderMatch> by stateMachine {
    fun isCancellable(session: ReadSession, dbBrandOrderMatch: DbFaireBrandOrderMatch): Boolean {
        return checkTransition(dbBrandOrderMatch, SyncState.CANCELLED).result is Result.Valid
    }
}

private val stateMachine = StateMachine.create<SyncState, DbFaireBrandOrderMatch> {
    currentState { it.sync_state }

    /**
     * Start state, the order merely exists
     */
    state(SyncState.START) {
        addTransition(SyncState.CANCELLED)
        addTransition(SyncState.NOT_READY_FOR_CREATE)
        addTransition(SyncState.READY_FOR_CREATE)
    }

    /**
     * The order has been cancelled before any action was taken
     */
    state(SyncState.CANCELLED) {
        addTransition(SyncState.START)
    }

    /**
     * Something is preventing this order from being created in the integration
     * eg: Missing an option match
     *
     * Can only cancel before [SyncState.CREATE_SUCCEEDED] and as long as you are NOT in an unsure error state
     * [SyncState.PRE_SEND], [SyncState.CREATE_MAYBE_FAILED] since you might have succeeded.
     */
    state(SyncState.NOT_READY_FOR_CREATE) {
        checkUnlinked()

        addTransition(SyncState.CANCELLED)

        addTransition(SyncState.READY_FOR_CREATE)
        addTransition(SyncState.NOT_READY_FOR_CREATE)
    }

    /**
     * This order is ready to be created in the integration
     */
    state(SyncState.READY_FOR_CREATE) {
        checkUnlinked()

        addTransition(SyncState.CANCELLED)

        addTransition(SyncState.READY_FOR_CREATE)
        addTransition(SyncState.NOT_READY_FOR_CREATE)

        addTransition(SyncState.PRE_SEND)
    }

    /**
     * This is an unsure error state.
     *
     * We are planning to send a non-idempotent `create` request.
     * If the send code executes, we will move out of this state to one of:
     *   - [SyncState.CREATE_MAYBE_FAILED] - Unknown response from Shopify
     *   - [SyncState.CREATE_SUCCEEDED] - Success response from Shopify
     *   - [SyncState.CREATE_FAILED] - Failure response from Shopify
     * The thread could die before or after sending, and then we don't know if the send happened.
     */
    state(SyncState.PRE_SEND) {
        checkUnlinked()
        addEntryCondition("must have a failure time set!") { it.failed_at != null }

        addTransition(SyncState.CREATE_MAYBE_FAILED)
        addTransition(SyncState.CREATE_SUCCEEDED)
        addTransition(SyncState.CREATE_FAILED)
    }

    /**
     * This is an unsure error state.
     *
     * We sent a non-idempotent `create` request and received an error back.
     * Unfortunately due to the error type (NETWORK, etc.) we are unsure if we actually succeeded.
     * Since it's non-idempotent, we need to check to see if the `create` succeeded to transition to the correct state.
     */
    state(SyncState.CREATE_MAYBE_FAILED) {
        checkUnlinked()
        addEntryCondition("must have a failure time set!") { it.failed_at != null }

        addTransition(SyncState.CREATE_SUCCEEDED)
        addTransition(SyncState.CREATE_FAILED)
    }

    state(SyncState.CREATE_FAILED) {
        checkUnlinked()

        addTransition(SyncState.CANCELLED)

        addTransition(SyncState.READY_FOR_CREATE)
        addTransition(SyncState.NOT_READY_FOR_CREATE)
    }

    /**
     * The order has been created
     */
    state(SyncState.CREATE_SUCCEEDED) {
        checkUnlinked()

        addTransition(SyncState.CREATE_PERSISTED)
    }

    /**
     * The created order has been persisted in our DB
     */
    state(SyncState.CREATE_PERSISTED) {
        // link the data before transitioning
        checkLinked()

        addTransition(SyncState.FULFILLMENT_PERSISTED)
        addTransition(SyncState.FULFILLMENT_FAILED)
        addTransition(SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE)
        addTransition(SyncState.CANCELLATION_FAILED_ON_FAIRE)
        addTransition(SyncState.CANCELLATION_FAILED_ON_SHOPIFY)
    }

    state(SyncState.FULFILLMENT_PERSISTED) {
        checkLinked()

        addTransition(SyncState.CANCELLATION_FAILED_ON_FAIRE)
    }

    state(SyncState.FULFILLMENT_FAILED) {
        checkLinked()

        addTransition(SyncState.CANCELLATION_FAILED_ON_FAIRE)
    }

    // State indicating that the order was canceled on Faire or on the integration and this cancellation was synced to the
    // other part
    state(SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE) {
        checkLinked()
    }

    // State indicating that the order was canceled on Shopify but was not cancellable on Faire due to business logic. For
    // example, the order was already shipped on Faire.
    state(SyncState.CANCELLATION_FAILED_ON_FAIRE) {
        checkLinked()
    }

    // State indicating that the order was canceled on Faire but could not be cancelled on Shopify.
    // For example, this could happen if the Shopify order is already paid for.
    state(SyncState.CANCELLATION_FAILED_ON_SHOPIFY) {
        checkLinked()
    }
}

private fun NodeBuilder<SyncState, DbFaireBrandOrderMatch>.checkUnlinked() {
    addEntryCondition("must not be linked to an integration order") {
        it.pos_order == null && it.posDraftOrder == null
    }
}

private fun NodeBuilder<SyncState, DbFaireBrandOrderMatch>.checkLinked() {
    addEntryCondition("must be linked to one integration order") {
        (it.pos_order != null) xor (it.posDraftOrder != null)
    }
}

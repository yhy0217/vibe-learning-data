package com.faire.product_based_collections

import com.faire.core.state_machine.StateMachine
import com.faire.proto.data.ProductBasedCollectionState

internal object ProductBasedCollectionStateMachine :
    StateMachine<ProductBasedCollectionState, DbProductBasedCollection> by productBasedCollectionStateMachine

/*
 * See original state machine diagram in jira here:
 * https://fairewholesale.atlassian.net/browse/FD-152623
 */

private val productBasedCollectionStateMachine =
    StateMachine.create<ProductBasedCollectionState, DbProductBasedCollection> {
        currentState { it.state }

        state(ProductBasedCollectionState.DRAFT) {
            addTransition(ProductBasedCollectionState.PUBLISHED)
            addTransition(ProductBasedCollectionState.DELETED)
        }

        state(ProductBasedCollectionState.ARCHIVED) {
            addTransition(ProductBasedCollectionState.PUBLISHED)
            addTransition(ProductBasedCollectionState.DELETED)
        }

        state(ProductBasedCollectionState.PUBLISHED) {
            addTransition(ProductBasedCollectionState.ARCHIVED)
            addTransition(ProductBasedCollectionState.DELETED)
        }

        // Terminal State
        state(ProductBasedCollectionState.DELETED) {
        }
    }

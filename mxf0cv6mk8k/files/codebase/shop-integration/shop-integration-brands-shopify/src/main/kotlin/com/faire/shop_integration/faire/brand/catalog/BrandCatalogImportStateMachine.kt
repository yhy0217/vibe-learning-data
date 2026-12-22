package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.state_machine.StateMachine
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState

internal object BrandCatalogImportStateMachine :
    StateMachine<BrandCatalogImportState, DbBrandCatalogImport> by stateMachine

private val stateMachine = StateMachine.create<BrandCatalogImportState, DbBrandCatalogImport> {
    currentState { it.state }

    /**
     * Start state; Brand submitted request for import
     */
    state(BrandCatalogImportState.CREATED) {
        addTransition(BrandCatalogImportState.STARTED)
        addTransition(BrandCatalogImportState.CANCELLED)
        addTransition(BrandCatalogImportState.EXPIRED)
        addTransition(BrandCatalogImportState.FAILED)
    }

    /**
     * Background job is started.
     */
    state(BrandCatalogImportState.STARTED) {
        addTransition(BrandCatalogImportState.PULLING_FROM_SHOPIFY)
        addTransition(BrandCatalogImportState.CANCELLED)
        addTransition(BrandCatalogImportState.EXPIRED)
        addTransition(BrandCatalogImportState.FAILED)
    }

    /**
     * Background job is pulling products from Shopify.
     */
    state(BrandCatalogImportState.PULLING_FROM_SHOPIFY) {
        addTransition(BrandCatalogImportState.PULLING_FROM_SHOPIFY)
        addTransition(BrandCatalogImportState.PULLED_FROM_SHOPIFY)
        addTransition(BrandCatalogImportState.FAILED)
        addTransition(BrandCatalogImportState.CANCELLED)
        addTransition(BrandCatalogImportState.EXPIRED)
    }

    /**
     * Background job has successfully pulled products from Shopify.
     */
    state(BrandCatalogImportState.PULLED_FROM_SHOPIFY) {
        addTransition(BrandCatalogImportState.PUSHING_TO_FAIRE)
        addTransition(BrandCatalogImportState.ENTITY_RESOLUTION)
        addTransition(BrandCatalogImportState.CANCELLED)
        addTransition(BrandCatalogImportState.EXPIRED)
        addTransition(BrandCatalogImportState.FAILED)
    }

    /**
     * Background job is pushing products to Faire.
     */
    state(BrandCatalogImportState.PUSHING_TO_FAIRE) {
        addTransition(BrandCatalogImportState.PUSHING_TO_FAIRE)
        addTransition(BrandCatalogImportState.SUCCEEDED)
        addTransition(BrandCatalogImportState.FAILED)
        addTransition(BrandCatalogImportState.CANCELLED)
        addTransition(BrandCatalogImportState.EXPIRED)
    }

    state(BrandCatalogImportState.ENTITY_RESOLUTION) {
        addTransition(BrandCatalogImportState.SUCCEEDED)
        addTransition(BrandCatalogImportState.FAILED)
        addTransition(BrandCatalogImportState.CANCELLED)
        addTransition(BrandCatalogImportState.EXPIRED)
    }

    /**
     * Background job failed on something after some number of retries.
     */
    state(BrandCatalogImportState.FAILED) {
        addTransition(BrandCatalogImportState.RETRY)
        // TODO(Jay): Remove this after mystry around double run is solved.
        addTransition(BrandCatalogImportState.FAILED)
    }

    /**
     * Background job succeeded.
     */
    state(BrandCatalogImportState.SUCCEEDED) {
        // terminal state.
    }

    /**
     * Background job was cancelled by user.
     */
    state(BrandCatalogImportState.CANCELLED) {
        addTransition(BrandCatalogImportState.RETRY)
    }

    /**
     * Background job was is to be retried.
     */
    state(BrandCatalogImportState.RETRY) {
        addTransition(BrandCatalogImportState.STARTED)
        addTransition(BrandCatalogImportState.EXPIRED)
    }

    /**
     * Background job expired.
     */
    state(BrandCatalogImportState.EXPIRED) {
        // terminal state.
    }
}

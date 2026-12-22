package com.faire.catalogs.false_oos

import com.faire.catalogs.false_oos.endpoint.FalseOosBannerAction
import com.faire.catalogs.false_oos.endpoint.FalseOosExclusionsAction
import com.faire.catalogs.false_oos.endpoint.FalseOosProductsAction
import com.faire.catalogs.false_oos.events.RestockEventListener
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

/**
 * Installs production-only false-OOS bindings: the HTTP WebActions plus the [RestockEventListener]
 * batch event consumer. Loaded only by the production [com.faire.catalogs.CatalogsModule], not by
 * [com.faire.catalogs.TestCatalogsAppModule], so their transitive dependencies (notably
 * `FalseOosDetectionService` → `WebBridgeInStockLookup` → Elasticsearch) don't need to resolve at
 * test-injector startup.
 *
 * Individual unit and integration tests that need one of these classes construct it directly with
 * mocked collaborators (see `FalseOosBannerActionTest`, `RestockEventListenerTest`), so they don't
 * depend on this module.
 */
internal object FalseOosWebActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<FalseOosBannerAction>())
        install(WebActionModule.create<FalseOosProductsAction>())
        install(WebActionModule.create<FalseOosExclusionsAction>())
        install(BatchEventConsumerModule.create<RestockEventListener>())
    }
}

package com.faire.carts.migrating

import com.faire.core.misk.inject.KAbstractModule

/**
 * Guice bindings for code shared by the backend monolith and the carts service during the
 * cart-summary cutover.
 *
 * Both runtimes install this module, so every binding added here must be valid in both. Bindings
 * that only one side needs belong in that side's own module.
 *
 * This module is temporary: it is deleted together with `carts-migrating` once the monolith no
 * longer serves the cart and checkout summary endpoints.
 */
object CartsMigratingCommonModule : KAbstractModule() {
    override fun configure() {
    }
}

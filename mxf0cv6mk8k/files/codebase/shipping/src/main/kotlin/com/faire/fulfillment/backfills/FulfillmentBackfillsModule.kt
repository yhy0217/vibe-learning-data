package com.faire.fulfillment.backfills

import com.faire.backfila.client.BackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal object FulfillmentBackfillsModule : KAbstractModule() {
    override fun configure() {
        install(BackfillModule.create<FulfillmentResyncBrandProductsBackfill>())
        install(BackfillModule.create<FulfillmentInboundShipmentBackfill>())
    }
}

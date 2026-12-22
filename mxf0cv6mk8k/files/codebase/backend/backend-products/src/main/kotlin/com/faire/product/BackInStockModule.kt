// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.backend.braze.eventsender.BrazeEventConfiguration
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.braze.BrazeEventName
import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration as CommsPlannerBrazeEventConfiguration

internal object BackInStockModule : KAbstractModule() {
    override fun configure() {
        bind<BackInStockSubscriber>().to<BackendBackInStockSubscriber>()
        bind<BackInStockSubscribedNotifier>().to<BackInStockSubscribedBrazeEventSender>()
        install(BatchEventConsumerModule.create<BackendBackInStockListener>())

        install(
            BrazeEventConfiguration
                .builder<BackInStockBrazeEventParameters>()
                .eventName(BrazeEventName.BACK_IN_STOCK)
                .senderClass<BackInStockBrazeEventSender>()
                .buildModule(),
        )
        install(
            CommsPlannerBrazeEventConfiguration
                .builder<BackInStockSubscribedBrazeEventParameters>()
                .eventName(BrazeEventName.BACK_IN_STOCK_SUBSCRIBED)
                .senderClass<BackInStockSubscribedBrazeEventSender>()
                .buildModule(),
        )
    }
}

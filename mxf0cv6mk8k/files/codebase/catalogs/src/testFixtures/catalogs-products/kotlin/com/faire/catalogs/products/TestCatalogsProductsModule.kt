package com.faire.catalogs.products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.post_transaction_work.TestPostTransactionWorkQueueModule
import com.faire.catalogs.products.actions.GetProductAction
import com.faire.catalogs.products.service.BackInStockNotificationWorkQueue
import com.faire.catalogs.products.tariff_code.RealTestTariffCodePredictor
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.seedMap
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.product.task.TestTariffCodePredictor
import com.google.inject.Key
import com.google.inject.matcher.Matchers
import misk.web.WebActionModule
import java.util.Optional

private val crudApiHelperSeedMap: Map<Key<*>, Any?> = mapOf(
    seedMapEntry(Optional.empty<RequestInformation>()),
    seedMapEntry(Optional.of(CurrentUserEntity.NoEntity)),
) + LocaleKey.ENGLISH.seedMap()

object TestCatalogsProductsModule : KAbstractModule() {
    override fun configure() {
        bind<TestTariffCodePredictor>().to<RealTestTariffCodePredictor>()
        install(WebActionModule.create<GetProductAction>())
        install(TestPostTransactionWorkQueueModule.dispatchingOnCommit(BackInStockNotificationWorkQueue))

        val actionScoperProvider = binder().getProvider(ActionScoper::class.java)
        binder().bindInterceptor(
            Matchers.subclassesOf(CatalogsCRUDApiHelper::class.java),
            Matchers.any(),
            { invocation ->
                val actionScoper = actionScoperProvider.get()
                if (actionScoper.inScope()) {
                    invocation.proceed()
                } else {
                    actionScoper.with(initialSeedData = crudApiHelperSeedMap) { invocation.proceed() }
                }
            },
        )
    }
}

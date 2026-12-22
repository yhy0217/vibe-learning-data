package com.faire.catalogs.pricing_parity.downrank

import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankScoreWriterAdapter
import com.faire.catalogs.pricing_parity.downrank.service.EgregiousMsrpDownrankSignalSource
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankScoreWriter
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalSource
import com.faire.catalogs.pricing_parity.downrank.task.SyncPricingDownrankProductsTask
import com.faire.common.DateTimes
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration

internal object PricingDownrankModule : KAbstractModule() {
    override fun configure() {
        bindSet<PricingDownrankSignalSource> {
            to<EgregiousMsrpDownrankSignalSource>()
        }

        bind<PricingDownrankScoreWriter>().to<DynamoPricingDownrankScoreWriterAdapter>()

        install(
            TaskConfiguration
                .builder<SyncPricingDownrankProductsTask>()
                .withCronSchedule("0 16 * * *", DateTimes.EASTERN_TIMEZONE)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )
    }
}

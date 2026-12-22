package com.faire.product.tariff_code

import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.task.TestTariffCodePredictor

object TestTariffCodePredictorModule : KAbstractModule() {
    override fun configure() {
        bind<TestTariffCodePredictor>().to<ServiceEventTestTariffCodePredictor>()
    }
}

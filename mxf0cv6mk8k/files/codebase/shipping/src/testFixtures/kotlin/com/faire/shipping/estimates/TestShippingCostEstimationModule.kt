package com.faire.shipping.estimates

import com.faire.common.test.ResettableFake
import com.faire.core.machine_learning.xgboost.FakeXGBoostModelRunner
import com.faire.core.machine_learning.xgboost.XGBoostModelRunner
import com.faire.core.misk.inject.KAbstractModule
import com.faire.inference.features.FakeInferenceFeatureStoreClientModule
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import com.google.inject.Module
import com.google.inject.util.Modules

class TestShippingCostEstimationModule(
    db: TestDb = TestDb.fromEnv(),
) : Module by Modules.override(TestShippingAppModule(db = db)).with(
    object : KAbstractModule() {
        override fun configure() {
            bind<XGBoostModelRunner>().to<FakeXGBoostModelRunner>()
            bindSet<ResettableFake> { to<FakeXGBoostModelRunner>() }
            install(FakeInferenceFeatureStoreClientModule)
        }
    },
)

package com.faire.product_catalogs.test_rule

import com.faire.ActionScopedCurrencyUnitProviderModule
import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider

internal object ProductCatalogRecordingTestModule : KAbstractModule() {
    override fun configure() {
        install(ActionScopedCurrencyUnitProviderModule())
        bindSet<ResettableFake> {
            to<TestActionScopedRequestInformationProvider>()
        }
    }
}

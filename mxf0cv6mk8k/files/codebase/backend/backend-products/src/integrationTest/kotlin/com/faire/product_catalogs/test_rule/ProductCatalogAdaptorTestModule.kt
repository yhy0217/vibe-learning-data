package com.faire.product_catalogs.test_rule

import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.product_catalogs.FakeProductCatalogTileAdaptor
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object ProductCatalogAdaptorTestModule : KAbstractModule() {
    override fun configure() {
        bindSet<ResettableFake> {
            to<FakeProductCatalogTileAdaptor>()
        }
    }

    @Provides
    @Singleton
    internal fun adaptor(fake: FakeProductCatalogTileAdaptor): LoggedInRenderableProductTileAdaptor = fake.adaptor
}

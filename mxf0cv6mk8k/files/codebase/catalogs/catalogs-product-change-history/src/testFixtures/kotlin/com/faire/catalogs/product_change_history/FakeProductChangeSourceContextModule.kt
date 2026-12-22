package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule

object FakeProductChangeSourceContextModule : KAbstractModule() {
    override fun configure() {
        bind<ProductChangeSourceContext>().to<FakeProductChangeSourceContext>()
        bindSet<ResettableFake> { to<FakeProductChangeSourceContext>() }
    }
}

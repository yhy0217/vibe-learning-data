package com.faire.product

import com.faire.catalogs.test.ReplicationBasedProductBuilderModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopEventHandlersModule
import com.faire.core.misk.inject.KAbstractModule

object ProductBuilderTestModule : KAbstractModule() {
    override fun configure() {
        install(ReplicationBasedProductBuilderModule)
        install(ReplicationBasedProductBuilderNoopEventHandlersModule)
        install(TestBackendConstructedProductLoaderModule)
        install(TestBackendTestProductImageCreatorModule)
    }
}

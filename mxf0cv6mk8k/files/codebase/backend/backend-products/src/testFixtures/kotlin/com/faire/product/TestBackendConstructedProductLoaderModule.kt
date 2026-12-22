package com.faire.product

import com.faire.catalogs.test.ReplicationBasedProductBuilder.CategoryTreeNodeProductEventEmitter
import com.faire.catalogs.test.ReplicationBasedProductBuilder.ConstructedProductLoader
import com.faire.core.misk.inject.KAbstractModule

object TestBackendConstructedProductLoaderModule : KAbstractModule() {
    override fun configure() {
        bind<ConstructedProductLoader>().to<BackendConstructedProductLoader>()
        bind<CategoryTreeNodeProductEventEmitter>().to<BackendCategoryTreeNodeProductEventEmitter>()
    }
}

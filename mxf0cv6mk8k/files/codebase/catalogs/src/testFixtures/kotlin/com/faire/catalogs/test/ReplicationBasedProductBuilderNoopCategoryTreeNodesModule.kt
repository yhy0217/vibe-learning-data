package com.faire.catalogs.test

import com.faire.catalogs.test.ReplicationBasedProductBuilder.CategoryTreeNodeProductEventEmitter
import com.faire.core.misk.inject.KAbstractModule

object ReplicationBasedProductBuilderNoopCategoryTreeNodesModule : KAbstractModule() {
    override fun configure() {
        bind<CategoryTreeNodeProductEventEmitter>().to<NoopCategoryTreeNodeProductEventEmitter>()
    }
}

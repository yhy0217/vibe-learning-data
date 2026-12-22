package com.faire.product

import com.faire.catalogs.test.TestProductImageCreator
import com.faire.core.misk.inject.KAbstractModule

object TestBackendTestProductImageCreatorModule : KAbstractModule() {
    override fun configure() {
        bind<TestProductImageCreator>().to<BackendTestProductImageCreator>()
    }
}

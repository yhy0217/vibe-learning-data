package com.faire.catalogs.product_attribute_coverage

import com.faire.core.misk.inject.KAbstractModule

object ProductAttributeCoverageMigratingModule : KAbstractModule() {
    override fun configure() {
        bind<ProductAttributeCoverageServiceSourceChecker>()
            .to<RealProductAttributeCoverageServiceSourceChecker>()
    }
}

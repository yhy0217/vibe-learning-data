package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.endpoint.GetProductAttributeCoveragePhaseAction
import com.faire.catalogs.product_attribute_coverage.endpoint.GetProductAttributeCoverageSummaryAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object ProductAttributeCoverageModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetProductAttributeCoverageSummaryAction>())
        install(WebActionModule.create<GetProductAttributeCoveragePhaseAction>())
    }
}

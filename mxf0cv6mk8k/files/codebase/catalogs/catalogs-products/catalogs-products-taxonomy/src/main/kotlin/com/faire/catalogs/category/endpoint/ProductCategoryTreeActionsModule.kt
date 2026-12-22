package com.faire.catalogs.category.endpoint

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal object ProductCategoryTreeActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ResetCategoryTreeNodeProductLinksAction>())
    }
}

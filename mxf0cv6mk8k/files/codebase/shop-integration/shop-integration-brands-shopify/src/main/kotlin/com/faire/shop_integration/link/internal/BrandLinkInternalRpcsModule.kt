package com.faire.shop_integration.link.internal

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class BrandLinkInternalRpcsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<InternalGetBrandLinkSummaryBlockingServer>())
        install(WebActionModule.create<InternalRetailerPosValidateTemporaryPosLinkKeyBlockingServer>())
        install(WebActionModule.create<RealFaireSyncInternalFetchBrandLinksBlockingServer>())
    }
}

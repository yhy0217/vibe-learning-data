package com.faire.shop_integration.location

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class PosLocationModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetPosLocationsAction>())
    }
}

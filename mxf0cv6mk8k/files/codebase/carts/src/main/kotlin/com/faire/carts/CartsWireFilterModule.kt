package com.faire.carts

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.WireGsonFilterModule

internal object CartsWireFilterModule : KAbstractModule() {
    override fun configure() {
        install(object : WireGsonFilterModule() {})
    }
}

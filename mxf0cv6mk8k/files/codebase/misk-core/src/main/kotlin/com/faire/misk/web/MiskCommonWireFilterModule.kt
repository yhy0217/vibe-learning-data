package com.faire.misk.web

import com.faire.core.gson.GsonModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.FilteredWireMessageTypeAdapterFactory
import com.faire.core.wire.WireFilterModule
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.web.marshall.WireMarshallerModule
import com.faire.misk.web.marshall.WireUnmarshallerModule

class MiskCommonWireFilterModule : KAbstractModule() {
    override fun configure() {
        install(object : GsonModule() {
            override fun configureGson() {
                addRedactedTypeAdapterFactory().to<FilteredWireMessageTypeAdapterFactory>()
            }
        })

        install(WireMarshallerModule)
        install(WireUnmarshallerModule)

        install(WireGsonFilterModule())
        install(WireFilterModule)
    }
}

package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.services.LayoutServiceRPCClient
import com.google.inject.Module
import com.google.inject.util.Modules

object FakeLayoutClientModule : Module by Modules.override(LayoutClientModule)
    .with(
        object : KAbstractModule() {
            override fun configure() {
                bind<LayoutServiceRPCClient>().to<FakeLayoutServiceRPCClient>()
            }
        },
    )

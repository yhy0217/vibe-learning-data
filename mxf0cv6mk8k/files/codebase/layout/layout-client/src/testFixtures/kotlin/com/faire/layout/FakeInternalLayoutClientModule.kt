package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.InternalLayoutServiceClient
import com.google.inject.Module
import com.google.inject.util.Modules

object FakeInternalLayoutClientModule : Module by Modules.override(InternalLayoutClientModule)
    .with(
        object : KAbstractModule() {
            override fun configure() {
                bind<InternalLayoutServiceClient>().to<FakeInternalLayoutServiceClient>()
            }
        },
    )

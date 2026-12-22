package com.faire.vendor.sapient.modules

import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.sapient.api.FakeSapientServiceApi
import com.faire.vendor.sapient.api.SapientServiceApi
import com.google.inject.Module
import com.google.inject.util.Modules

internal object FakeSapientModule : Module by Modules.override(SapientModule)
    .with(object : KAbstractModule() {
        override fun configure() {
            bind<SapientServiceApi>().to<FakeSapientServiceApi>()
        }
    })

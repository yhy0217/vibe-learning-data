package com.faire.layout.money

import com.faire.core.misk.inject.KAbstractModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.google.inject.Module
import com.google.inject.util.Modules

object TestLayoutConversionRateRetrieverModule :
    Module by Modules.override(LayoutConversionRateRetrieverModule).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            }
        },
    )

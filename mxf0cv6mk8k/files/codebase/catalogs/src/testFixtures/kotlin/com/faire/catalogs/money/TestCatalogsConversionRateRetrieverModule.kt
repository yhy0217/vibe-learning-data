package com.faire.catalogs.money

import com.faire.core.misk.inject.KAbstractModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.google.inject.Module
import com.google.inject.util.Modules

object TestCatalogsConversionRateRetrieverModule :
    Module by Modules.override(CatalogsConversionRateRetrieverModule).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            }
        },
    )

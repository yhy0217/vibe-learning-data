package com.faire.carts

import com.faire.core.misk.inject.KAbstractModule
import com.faire.money.CartsConversionRateRetrieverModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.google.inject.Module
import com.google.inject.util.Modules

object TestCartsConversionRateRetrieverModule :
    Module by Modules.override(CartsConversionRateRetrieverModule).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            }
        },
    )

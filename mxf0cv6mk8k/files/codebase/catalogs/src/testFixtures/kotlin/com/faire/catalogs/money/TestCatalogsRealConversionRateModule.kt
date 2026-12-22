package com.faire.catalogs.money

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import com.google.inject.util.Modules
import org.junit.jupiter.api.extension.BeforeEachCallback

object TestCatalogsRealConversionRateModule :
    Module by Modules.override(TestCatalogsAppModule).with(
        CatalogsConversionRateRetrieverModule,
        object : KAbstractModule() {
            override fun configure() {
                multibind<BeforeEachCallback>().to<CatalogsTestConversionRateSeeder>()
            }
        },
    )

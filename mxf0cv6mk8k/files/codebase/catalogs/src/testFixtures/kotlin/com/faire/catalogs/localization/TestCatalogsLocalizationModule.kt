package com.faire.catalogs.localization

import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import com.google.inject.util.Modules

object TestCatalogsLocalizationModule : Module by Modules.override(CatalogsLocalizationModule).with(
    object : KAbstractModule() {
        override fun configure() {
            install(TestStringTranslatorModule)
            install(TestCatalogsLocalizableEntitiesModule)
        }
    },
)

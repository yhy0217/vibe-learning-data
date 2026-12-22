package com.faire.layout_compiler

import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.category_page.CatNavSearchMemo
import com.faire.layout.category_page.CatNavSearchMemoProvider
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator
import com.faire.layout_compiler.layout_enrichment.ImageFanTilePopulator
import com.faire.layout_compiler.layout_translator.LayoutStringTranslationCheckerModule
import com.google.inject.TypeLiteral
import com.google.inject.assistedinject.FactoryModuleBuilder
import com.google.inject.multibindings.OptionalBinder
import misk.scope.ActionScopedProviderModule

object SharedLayoutCompilerModule : KAbstractModule() {
    override fun configure() {
        install(FactoryModuleBuilder().build(LayoutCalculator.Factory::class.java))
        install(LayoutStringTranslationCheckerModule)
        OptionalBinder.newOptionalBinder(binder(), ImageFanTilePopulator::class.java)
            .setDefault().to(ImageFanTileLayoutElementDataPopulator::class.java)
        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    type = object : TypeLiteral<CatNavSearchMemo>() {},
                    providerType = CatNavSearchMemoProvider::class,
                )
            }
        })
    }
}

package com.faire.layout_compiler.layout_translator

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

object LayoutStringTranslationCheckerModule : KAbstractModule() {
    override fun configure() {
        bind<LayoutElementTranslator.LayoutStringTranslationChecker>().to<RealLayoutStringTranslationChecker>()
    }
}

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RealLayoutStringTranslationChecker @Inject constructor(
    private val actionScopedLayoutCalculatorContext: ActionScoped<LayoutCalculatorContext>,
) : LayoutElementTranslator.LayoutStringTranslationChecker {

    override fun shouldPerformRealStringTranslation(): Boolean {
        val layoutCalculatorContext = actionScopedLayoutCalculatorContext.get()

        return !layoutCalculatorContext.isRunningCalculator
    }
}

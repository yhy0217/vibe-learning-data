package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck

internal abstract class DiagnosticRule(
    val stage: SyncStageKey,
    vararg sections: DiagnosticSection<*>,
) {
    val requiredSections: Set<DiagnosticSection<*>> = sections.toSet()

    open fun appliesTo(context: DiagnosticContext): Boolean = true

    abstract fun evaluate(context: DiagnosticContext): List<DiagnosticCheck>
}

internal abstract class SingleCheckRule(
    stage: SyncStageKey,
    vararg sections: DiagnosticSection<*>,
) : DiagnosticRule(stage, *sections) {
    abstract fun check(context: DiagnosticContext): DiagnosticCheck

    final override fun evaluate(context: DiagnosticContext): List<DiagnosticCheck> = listOf(check(context))
}

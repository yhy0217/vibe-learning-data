package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

internal interface DiagnosticSectionLoader<T : Any> {
    val section: DiagnosticSection<T>

    val dependsOn: Set<DiagnosticSection<*>>

    fun load(context: DiagnosticContext): T?
}

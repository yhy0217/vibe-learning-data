package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import org.joda.time.DateTime

internal class DiagnosticsEngine(loaders: List<DiagnosticSectionLoader<*>>) {
    private val loadersBySection: Map<DiagnosticSection<*>, DiagnosticSectionLoader<*>> =
        loaders.associateBy { it.section }

    init {
        require(loadersBySection.size == loaders.size) { "Each diagnostic section needs exactly one loader" }
    }

    fun start(subject: DiagnosticSubject, evaluatedAt: DateTime): DiagnosticRun =
        DiagnosticRun(subject, evaluatedAt, loadersBySection)
}

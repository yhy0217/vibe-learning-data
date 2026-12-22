package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import org.joda.time.DateTime

internal class DiagnosticContext(
    val subject: DiagnosticSubject,
    val evaluatedAt: DateTime,
    private val sections: Map<DiagnosticSection<*>, Any> = mapOf(),
) {
    operator fun <T : Any> get(section: DiagnosticSection<T>): T {
        val value = checkNotNull(sections[section]) {
            "Diagnostic section $section isn't in this context; add it to the rule's or loader's required sections"
        }
        return section.type.java.cast(value)
    }

    fun <T : Any> withSection(section: DiagnosticSection<T>, value: T): DiagnosticContext =
        DiagnosticContext(subject, evaluatedAt, sections + (section to value))
}

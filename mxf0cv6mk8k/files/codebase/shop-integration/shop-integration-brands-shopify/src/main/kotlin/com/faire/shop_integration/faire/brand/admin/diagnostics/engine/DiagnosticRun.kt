package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncStage
import org.joda.time.DateTime

internal class DiagnosticRun(
    private val subject: DiagnosticSubject,
    private val evaluatedAt: DateTime,
    private val loadersBySection: Map<DiagnosticSection<*>, DiagnosticSectionLoader<*>>,
) {
    private val values = mutableMapOf<DiagnosticSection<*>, Any?>()
    private val inProgress = mutableSetOf<DiagnosticSection<*>>()

    fun evaluate(rules: List<DiagnosticRule>): Map<SyncStageKey, SyncStage> {
        val checksByStage = rules
            .mapNotNull { rule ->
                contextFor(rule.requiredSections)
                    ?.takeIf { rule.appliesTo(it) }
                    ?.let { context -> rule.stage to rule.evaluate(context) }
            }
            .groupBy({ it.first }, { it.second })
        return checksByStage.mapValues { (stage, checks) -> DiagnosticChecks.stage(stage, checks.flatten()) }
    }

    fun contextFor(sections: Set<DiagnosticSection<*>>): DiagnosticContext? {
        val loaded = sections.associateWith { section -> load(section) ?: return null }
        return DiagnosticContext(subject, evaluatedAt, loaded)
    }

    private fun load(section: DiagnosticSection<*>): Any? {
        if (section in values) {
            return values[section]
        }
        check(inProgress.add(section)) { "Diagnostic section $section depends on itself" }
        val loader = checkNotNull(loadersBySection[section]) { "No loader for diagnostic section $section" }
        val value = contextFor(loader.dependsOn)?.let { loader.load(it) }
        inProgress.remove(section)
        values[section] = value
        return value
    }
}

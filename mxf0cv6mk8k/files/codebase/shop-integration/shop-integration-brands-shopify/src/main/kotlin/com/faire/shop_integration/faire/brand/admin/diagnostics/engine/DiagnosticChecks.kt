package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncStage

private const val NEEDS_ACTIVE_BRAND_LINK = "needs_active_brand_link"

internal object DiagnosticChecks {
    fun pass(
        id: String,
        rule: String,
        evidence: List<String> = listOf(),
        note: String? = null,
        codeReference: String? = null,
        guidanceKey: String = id,
        contentField: String? = null,
    ): DiagnosticCheck =
        build(id, rule, DiagnosticCheckStatus.PASS, null, evidence, note, codeReference, guidanceKey, contentField)

    fun fail(
        id: String,
        rule: String,
        impact: SyncFailureImpact,
        evidence: List<String> = listOf(),
        note: String? = null,
        codeReference: String? = null,
        guidanceKey: String = id,
        contentField: String? = null,
    ): DiagnosticCheck =
        build(id, rule, DiagnosticCheckStatus.FAIL, impact, evidence, note, codeReference, guidanceKey, contentField)

    fun cannotVerify(
        id: String,
        rule: String,
        evidence: List<String> = listOf(),
        note: String? = null,
        codeReference: String? = null,
        guidanceKey: String = id,
        contentField: String? = null,
    ): DiagnosticCheck =
        build(id, rule, DiagnosticCheckStatus.CANNOT_VERIFY, null, evidence, note, codeReference, guidanceKey, contentField)

    fun needsActiveBrandLink(id: String, rule: String, codeReference: String? = null): DiagnosticCheck = cannotVerify(
        id = id,
        rule = rule,
        evidence = listOf("This check needs exactly one active brand link on the Shopify link."),
        codeReference = codeReference,
        guidanceKey = NEEDS_ACTIVE_BRAND_LINK,
    )

    fun check(
        id: String,
        rule: String,
        failed: Boolean,
        impact: SyncFailureImpact,
        evidence: List<String> = listOf(),
        note: String? = null,
        codeReference: String? = null,
        guidanceKey: String = id,
        contentField: String? = null,
    ): DiagnosticCheck = build(
        id = id,
        rule = rule,
        status = if (failed) DiagnosticCheckStatus.FAIL else DiagnosticCheckStatus.PASS,
        impact = impact.takeIf { failed },
        evidence = evidence,
        note = note,
        codeReference = codeReference,
        guidanceKey = guidanceKey,
        contentField = contentField,
    )

    fun stage(stage: SyncStageKey, checks: List<DiagnosticCheck>): SyncStage = SyncStage(
        title = stage.title,
        checks = checks,
    )

    private fun build(
        id: String,
        rule: String,
        status: DiagnosticCheckStatus,
        impact: SyncFailureImpact?,
        evidence: List<String>,
        note: String?,
        codeReference: String?,
        guidanceKey: String,
        contentField: String?,
    ): DiagnosticCheck = DiagnosticCheck(
        id = id,
        guidanceKey = guidanceKey,
        rule = rule,
        status = status,
        impact = impact,
        evidence = evidence,
        note = note,
        codeReference = codeReference,
        contentField = contentField,
    )
}

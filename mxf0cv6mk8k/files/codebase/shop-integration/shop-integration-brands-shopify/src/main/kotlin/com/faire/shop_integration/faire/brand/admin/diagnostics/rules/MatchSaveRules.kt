package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections

internal object FaireProductReplicatedRule : SingleCheckRule(SyncStageKey.BULK_MATCH_SAVE, DiagnosticSections.PRODUCT_MATCHES) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "match_product_replicated"
        val rule = "Linked Faire product is in shop-integration's copy of the catalog"
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val token = matches.singleMatchedFaireProductToken
            ?: return DiagnosticChecks.cannotVerify(id, rule, listOf("Needs exactly one linked Faire product"))
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = token !in matches.replicaFaireProductsByToken,
            impact = SyncFailureImpact.PRODUCT_FAILED,
            evidence = listOf("Faire product $token"),
            codeReference = "BrandCatalogImportService.attemptPersistProductMatch",
        )
    }
}

internal object FaireOptionsReplicatedRule : SingleCheckRule(SyncStageKey.BULK_MATCH_SAVE, DiagnosticSections.PRODUCT_MATCHES) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "match_options_replicated"
        val rule = "Linked Faire variants are in shop-integration's copy of the catalog"
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val liveMatched = matches.matches.filter { it.status == MatchStatus.MATCHED && it.posOptionDeleted == false }
        if (liveMatched.isEmpty()) {
            return DiagnosticChecks.cannotVerify(id, rule, listOf("No live variant is linked yet"))
        }
        val missing = liveMatched.filter { it.faireOptionToken !in matches.faireOptionsByToken }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = missing.isNotEmpty(),
            impact = SyncFailureImpact.PRODUCT_FAILED,
            evidence = missing.map { "Faire variant ${it.faireOptionToken} not replicated yet" }
                .ifEmpty { listOf("${liveMatched.size} linked variants replicated") },
            codeReference = "BrandCatalogImportService.persistProductMatchAfterReplication",
        )
    }
}

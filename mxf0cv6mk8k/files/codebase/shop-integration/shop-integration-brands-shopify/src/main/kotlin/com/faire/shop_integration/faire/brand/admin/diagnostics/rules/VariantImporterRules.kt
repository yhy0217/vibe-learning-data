package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.LiveCatalogSnapshot

private const val IMPORTER_REF = "BrandPosProductOptionImporter.importPosProductOptions"

internal object VariantEligibilityRule : DiagnosticRule(
    SyncStageKey.VARIANT_ELIGIBILITY,
    *VariantEligibilityEvaluator.REQUIRED_SECTIONS,
) {
    override fun evaluate(context: DiagnosticContext): List<DiagnosticCheck> =
        VariantEligibilityEvaluator.evaluate(context).map { it.check }
}

internal abstract class VariantCountRule(
    private val id: String,
    private val rule: String,
    private val noun: String,
    private val counts: (VariantEligibility) -> Boolean,
) : SingleCheckRule(SyncStageKey.VARIANT_IMPORTER, *VariantEligibilityEvaluator.REQUIRED_SECTIONS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val rows = VariantEligibilityEvaluator.evaluate(context)
        val count = rows.count(counts)
        return when {
            count > 0 -> DiagnosticChecks.pass(id, rule, listOf("$count $noun"), codeReference = IMPORTER_REF)
            rows.any { it.eligible == null } -> DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = listOf("Some variants couldn't be evaluated"),
                codeReference = IMPORTER_REF,
            )
            else -> DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.SILENT_SKIP,
                evidence = listOf("0 $noun"),
                codeReference = IMPORTER_REF,
            )
        }
    }
}

internal object ImporterHasEligibleVariantsRule : VariantCountRule(
    id = "importer_has_eligible_options",
    rule = "At least one variant passes the eligibility rules",
    noun = "eligible variants",
    counts = { it.eligible == true },
)

internal object ImporterHasNewVariantsRule : VariantCountRule(
    id = "importer_has_new_options",
    rule = "At least one eligible variant is not linked yet",
    noun = "eligible unlinked variants",
    counts = { it.eligible == true && !it.matched },
)

internal object ImporterFaireProductNotSoftDeletedRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORTER,
    DiagnosticSections.PRODUCT_MATCHES,
    DiagnosticSections.LIVE_CATALOG,
) {
    private const val ID = "importer_faire_product_not_soft_deleted"
    private const val RULE = "Linked Faire product is not deleted"

    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val faireProductToken = matches.singleMatchedFaireProductToken
            ?: return DiagnosticChecks.cannotVerify(
                id = ID,
                rule = RULE,
                evidence = listOf("Needs exactly one linked Faire product"),
                guidanceKey = "$ID:unknown",
            )
        val liveCatalog = context[DiagnosticSections.LIVE_CATALOG]
        val liveProduct = liveCatalog.productOrNull(faireProductToken)
        if (liveProduct != null) {
            val evidence = listOf("Catalog service lifecycle state: ${liveProduct.lifecycleState}")
            return if (liveProduct.lifecycleState == SOFT_DELETED) {
                softDeleted(evidence)
            } else {
                DiagnosticChecks.pass(id = ID, rule = RULE, evidence = evidence, codeReference = IMPORTER_REF)
            }
        }

        val reason = (liveCatalog as? LiveCatalogSnapshot.Unavailable)?.reason
            ?: "Faire product $faireProductToken not returned by the catalog service"
        val replicaState = matches.replicaFaireProductsByToken[faireProductToken]?.lifecycleState
        if (replicaState == SOFT_DELETED) {
            return softDeleted(listOf("shop-integration copy: $replicaState", reason))
        }
        return DiagnosticChecks.cannotVerify(
            id = ID,
            rule = RULE,
            evidence = listOf("shop-integration copy: ${replicaState ?: "missing"}", reason),
            codeReference = IMPORTER_REF,
            guidanceKey = "$ID:unknown",
        )
    }

    private fun softDeleted(evidence: List<String>): DiagnosticCheck = DiagnosticChecks.fail(
        id = ID,
        rule = RULE,
        impact = SyncFailureImpact.SILENT_SKIP,
        evidence = evidence,
        codeReference = IMPORTER_REF,
        guidanceKey = "$ID:fail",
    )
}

internal object ImporterPushSucceedsRule : SingleCheckRule(SyncStageKey.VARIANT_IMPORTER, DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck = DiagnosticChecks.cannotVerify(
        id = "importer_push_succeeds",
        rule = "Variant update call to Faire succeeds",
        evidence = listOf("The outcome of the update call isn't stored anywhere"),
        codeReference = "BrandPosProductOptionImportJobHandler.handleInTokenScope",
        guidanceKey = "importer_push_succeeds:unknown",
    )
}

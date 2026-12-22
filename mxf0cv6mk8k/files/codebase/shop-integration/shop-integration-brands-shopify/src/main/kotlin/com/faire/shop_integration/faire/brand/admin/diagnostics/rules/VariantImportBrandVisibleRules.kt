package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.common.mapToSet
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.sync.variant_import.VariationNameNormalizer

private const val EARLIER_FAILURE_NOTE =
    "The real validator stops at a different failure first, so the brand sees no warning for this one."

internal object CrossMatchRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_BRAND_VISIBLE,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.PRODUCT_MATCHES,
    DiagnosticSections.VARIANT_IMPORT_VERDICTS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "cross_match"
        val rule = "Every linked variant is linked to the same Faire product"
        if (context[DiagnosticSections.BRAND_LINKS].activeBrandLink == null) {
            return DiagnosticChecks.needsActiveBrandLink(id, rule)
        }
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val breakdown = matches.matchedFaireOptionsByPosOptionId.values
            .groupBy({ it.productToken }, { it.token })
            .map { (productToken, optionTokens) -> "Faire product $productToken: ${optionTokens.joinToString()}" }
        if (!isCrossMatched(context)) {
            return DiagnosticChecks.pass(id = id, rule = rule, evidence = breakdown)
        }
        val brandIsWarned = context[DiagnosticSections.VARIANT_IMPORT_VERDICTS].brandIsWarned
        return DiagnosticChecks.fail(
            id = id,
            rule = rule,
            impact = if (brandIsWarned) SyncFailureImpact.BRAND_WARNING else SyncFailureImpact.SILENT_SKIP,
            evidence = breakdown,
            note = if (brandIsWarned) null else EARLIER_FAILURE_NOTE,
            codeReference = "MatchedFaireProductResolver.resolve",
        )
    }

    private fun isCrossMatched(context: DiagnosticContext): Boolean =
        context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireProductTokens.size >= 2
}

internal object FaireOnlyVariationsRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_BRAND_VISIBLE,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.PRODUCT_MATCHES,
    DiagnosticSections.VARIANT_IMPORT_VERDICTS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "faire_only_variations"
        val rule = "Every Faire variation name also exists on the Shopify product"
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val faireProductToken = matches.singleMatchedFaireProductToken
            ?: return DiagnosticChecks.cannotVerify(id, rule, listOf("Needs exactly one linked Faire product"))
        val replicaProduct = matches.replicaFaireProductsByToken[faireProductToken]
            ?: return DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = listOf("Faire product $faireProductToken isn't in shop-integration's copy yet"),
            )

        val posNames = context[DiagnosticSections.SHOPIFY_PRODUCT].variationNames
        val posCanonicalNames = posNames.mapToSet { VariationNameNormalizer.canonicalize(it) }
        val faireOnlyNames = replicaProduct.variationNames.filterNot { VariationNameNormalizer.canonicalize(it) in posCanonicalNames }
        val evidence = listOf(
            "Faire variation names: ${DiagnosticEvidence.joinOrNone(replicaProduct.variationNames)}",
            "Shopify variation names: ${DiagnosticEvidence.joinOrNone(posNames)}",
        )
        if (faireOnlyNames.isEmpty()) {
            return DiagnosticChecks.pass(id = id, rule = rule, evidence = evidence)
        }

        val brandIsWarned = context[DiagnosticSections.VARIANT_IMPORT_VERDICTS].brandIsWarned &&
            matches.matchedFaireProductTokens.size < 2
        val posLowercaseNames = posNames.mapToSet { it.trim().lowercase() }
        val caseOnlyNames = faireOnlyNames.filter { it.trim().lowercase() in posLowercaseNames }
        val notes = listOfNotNull(
            EARLIER_FAILURE_NOTE.takeUnless { brandIsWarned },
            caseOnlyNames.takeIf { it.isNotEmpty() }?.let { "Differs only by case or spacing: ${it.joinToString()}" },
        )
        return DiagnosticChecks.fail(
            id = id,
            rule = rule,
            impact = if (brandIsWarned) SyncFailureImpact.BRAND_WARNING else SyncFailureImpact.SILENT_SKIP,
            evidence = evidence + "Only on the Faire product: ${faireOnlyNames.joinToString()}",
            note = notes.joinToString(" ").ifEmpty { null },
            codeReference = "BrandProductOptionsImportValidator.validate",
        )
    }
}

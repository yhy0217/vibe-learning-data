package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections

private const val VALIDATOR_REF = "BrandProductOptionsImportValidator.validate"
private const val MATCHED_PRODUCT_REF = "MatchedFaireProductResolver.resolve"

internal object PosLinkSourceRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val posSource = context[DiagnosticSections.SHOPIFY_PRODUCT].posSource
        return DiagnosticChecks.check(
            id = "pos_link_source",
            rule = "Shopify link is the brand's Shopify sales channel link",
            failed = posSource != SHOPIFY_SALES_CHANNEL_BRAND,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("pos_source = $posSource"),
            codeReference = VALIDATOR_REF,
        )
    }
}

internal object ActiveBrandLinkRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.BRAND_LINKS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val brandLinks = context[DiagnosticSections.BRAND_LINKS]
        val activeCount = brandLinks.activeBrandLinks.size
        return DiagnosticChecks.check(
            id = "active_brand_link",
            rule = "Shopify link has exactly one active (LINKING or LINKED) brand link",
            failed = activeCount != 1,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = brandLinks.brandLinks.map { "Brand link ${it.token}: ${it.linkState}" }
                .ifEmpty { listOf("No brand links on this Shopify link") },
            note = if (activeCount > 1) {
                "Several active brand links: BrandLinkQueries.findActiveByPosLinkToken throws for this product."
            } else {
                null
            },
            codeReference = "BrandLinkQueries.findActiveByPosLinkToken",
        )
    }
}

internal object OnboardingStageRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.BRAND_LINKS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "onboarding_stage"
        val rule = "Brand finished Shopify integration setup"
        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink
            ?: return DiagnosticChecks.needsActiveBrandLink(id, rule)
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = activeBrandLink.integrationOnboardingStage != PREFERENCES_SAVED,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("integration_onboarding_stage = ${activeBrandLink.integrationOnboardingStage}"),
            codeReference = VALIDATOR_REF,
        )
    }
}

internal object ReleaseGateRule : SingleCheckRule(SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS, DiagnosticSections.BRAND_LINKS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "release_gate"
        val rule = "Brand is released for product auto-creation"
        val isReleased = context[DiagnosticSections.BRAND_LINKS].isReleased
            ?: return DiagnosticChecks.needsActiveBrandLink(id, rule)
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = !isReleased,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf(
                "Release status (database flags and settings): ${if (isReleased) "released" else "not released"}",
            ),
            codeReference = "ProductAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink",
        )
    }
}

internal object PosProductNotDeletedRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val deleted = context[DiagnosticSections.SHOPIFY_PRODUCT].deleted
        return DiagnosticChecks.check(
            id = "pos_product_not_deleted",
            rule = "Shopify product is not deleted",
            failed = deleted,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("deleted = $deleted"),
            codeReference = VALIDATOR_REF,
        )
    }
}

internal object HasUndeletedVariantsRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        return DiagnosticChecks.check(
            id = "has_undeleted_options",
            rule = "Shopify product has at least one variant that isn't deleted",
            failed = product.undeletedVariants.isEmpty(),
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("${product.undeletedVariants.size} of ${product.variants.size} variants are not deleted"),
            codeReference = VALIDATOR_REF,
        )
    }
}

internal object MatchedToFaireProductRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.PRODUCT_MATCHES,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "matched_to_faire_product"
        val rule = "Shopify product has a variant linked to a Faire product"
        if (context[DiagnosticSections.BRAND_LINKS].activeBrandLink == null) {
            return DiagnosticChecks.needsActiveBrandLink(id, rule)
        }
        val matchedFaireProductTokens = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireProductTokens
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = matchedFaireProductTokens.isEmpty(),
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("Linked Faire products: ${DiagnosticEvidence.joinOrNone(matchedFaireProductTokens)}"),
            codeReference = MATCHED_PRODUCT_REF,
        )
    }
}

internal object HasUnmatchedVariantRule : SingleCheckRule(
    SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.PRODUCT_MATCHES,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "has_unmatched_option"
        val rule = "Shopify product has at least one variant not yet linked"
        if (context[DiagnosticSections.BRAND_LINKS].activeBrandLink == null) {
            return DiagnosticChecks.needsActiveBrandLink(id, rule)
        }
        val undeletedVariants = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
        val matchedByPosOptionId = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireOptionsByPosOptionId
        val unmatchedCount = undeletedVariants.count { it.id !in matchedByPosOptionId }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = undeletedVariants.isNotEmpty() && unmatchedCount == 0,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("$unmatchedCount of ${undeletedVariants.size} live variants are unlinked"),
            note = "The real validator checks this after the two brand-visible checks.",
            codeReference = VALIDATOR_REF,
        )
    }
}

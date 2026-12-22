package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportService

private const val CATALOG_IMPORT_REF = "BrandCatalogImportService"
private const val STORED_VALIDATION_REF = "ShopifyPosProductValidationResultsQueries.findValidByPosProductIds"

internal object ShopifyStatusImportableRule : SingleCheckRule(
    SyncStageKey.BULK_SELECTION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val status = context[DiagnosticSections.SHOPIFY_PRODUCT].shopifyStatus
        return DiagnosticChecks.check(
            id = "sel_shopify_status_importable",
            rule = "Shopify product status can be imported (not archived or draft)",
            failed = status in BrandCatalogImportService.SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
            impact = SyncImpactResolver.bulkExclusion(context[DiagnosticSections.BRAND_LINKS].isReleased),
            evidence = listOf("Shopify status as of last pull: ${status ?: "unknown"}"),
            codeReference = "$CATALOG_IMPORT_REF.fetchProductsToImportData",
        )
    }
}

internal object NotDeletedOrUnpublishedRule : SingleCheckRule(
    SyncStageKey.BULK_SELECTION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val deleted = context[DiagnosticSections.SHOPIFY_PRODUCT].deleted
        return DiagnosticChecks.check(
            id = "sel_not_deleted_or_unpublished",
            rule = "Shopify product is live on the Faire sales channel",
            failed = deleted,
            impact = SyncImpactResolver.bulkExclusion(context[DiagnosticSections.BRAND_LINKS].isReleased),
            evidence = listOf("deleted = $deleted"),
            note = "Deleted in Shopify and unpublished from the Faire channel both set this flag.",
            codeReference = "PosProductQueries.findActiveIdsToImportByPosLink",
        )
    }
}

internal object NotExcludedByPreferenceRule : SingleCheckRule(
    SyncStageKey.BULK_SELECTION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val preferences = context[DiagnosticSections.SHOPIFY_PRODUCT].importPreferences
        return DiagnosticChecks.check(
            id = "sel_not_excluded_by_preference",
            rule = "Brand hasn't excluded the product from importing",
            failed = preferences.any { !it.importToFaire && it.setByUser },
            impact = SyncImpactResolver.bulkExclusion(context[DiagnosticSections.BRAND_LINKS].isReleased),
            evidence = preferences
                .map { "import_to_faire = ${it.importToFaire}, set_by_user = ${it.setByUser}, state = ${it.state}" }
                .ifEmpty { listOf("No import preference stored") },
            codeReference = "PosProductQueries.addNotExcludedFromImporting",
        )
    }
}

internal object NoVariantAlreadyMatchedRule : SingleCheckRule(
    SyncStageKey.BULK_SELECTION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.PRODUCT_MATCHES,
) {
    private val DELETED_STATUSES = setOf(MatchStatus.DELETED, MatchStatus.DELETED_FROM_FAIRE)

    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "sel_no_option_already_matched"
        val rule = "No variant of the product has an existing link"
        val brandLinks = context[DiagnosticSections.BRAND_LINKS]
        if (brandLinks.activeBrandLink == null) {
            return DiagnosticChecks.needsActiveBrandLink(id, rule)
        }
        val activeMatches = context[DiagnosticSections.PRODUCT_MATCHES].matches.filter { it.status !in DELETED_STATUSES }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = activeMatches.isNotEmpty(),
            impact = SyncImpactResolver.bulkExclusion(brandLinks.isReleased),
            evidence = activeMatches
                .map { "Shopify variant ${it.posOptionExternalId}: ${it.status}" }
                .ifEmpty { listOf("No MATCHED, UNMATCHED or IGNORED rows") },
            codeReference = "BrandProductOptionMatchQueries.findPosOptionIdsWithNonDeletedMatches",
        )
    }
}

internal object ValidatedOrReleasedRule : SingleCheckRule(
    SyncStageKey.BULK_SELECTION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.STORED_VALIDATION,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "sel_validated_or_released"
        val rule = "Product passed stored validation, or the brand is released to import it as a draft"
        val isReleased = context[DiagnosticSections.BRAND_LINKS].isReleased
            ?: return DiagnosticChecks.needsActiveBrandLink(id, rule, "$CATALOG_IMPORT_REF.getFinalPosProductIdsForImport")
        val storedErrors = context[DiagnosticSections.STORED_VALIDATION].flags?.errors
        val evidence = listOf(
            "Stored validation: ${storedErrors?.joinToString()?.ifEmpty { "valid" } ?: "no stored result"}",
            "Released for auto-creation: $isReleased",
        )
        return when {
            isReleased -> DiagnosticChecks.pass(
                id = id,
                rule = rule,
                evidence = evidence,
                note = if (storedErrors.isNullOrEmpty()) null else "Errors don't block it; it imports as a draft instead.",
            )
            storedErrors == null -> DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.EXCLUDED,
                evidence = evidence,
                note = "Bulk import only selects products with a stored, error-free validation result.",
                codeReference = STORED_VALIDATION_REF,
            )
            else -> DiagnosticChecks.check(
                id = id,
                rule = rule,
                failed = storedErrors.isNotEmpty(),
                impact = SyncFailureImpact.EXCLUDED,
                evidence = evidence,
                codeReference = STORED_VALIDATION_REF,
            )
        }
    }
}
